#!/system/bin/sh
set -eu

action=$1
state_dir=$2

fail() {
    printf 'ERROR=%s\n' "$1"
    exit 1
}

[ "$(id -u)" = 0 ] || fail root
[ "$(am get-current-user)" = 0 ] || fail primary

get_restriction() {
    pm get-user-restriction --user 0 "$1"
}

set_restriction() {
    pm set-user-restriction --user 0 "$1" "$2"
}

read_user_state() {
    users=$(dumpsys user)
    base=$(printf '%s\n' "$users" | awk '
        /^  UserInfo\{0:/ { owner = 1; next }
        /^  UserInfo\{/ { owner = 0 }
        owner && /^    Restrictions:$/ { found = 1; active = 1; next }
        owner && /^    Device policy restrictions:$/ { active = 0 }
        active && owner { print $1 }
        END { if (!found) exit 1 }
    ') || fail unreadable
}

is_base_restricted() {
    printf '%s\n' "$base" | grep -Fqx "$1"
}

maximum_users() {
    pm get-max-users | awk -F ': ' '/^Maximum supported users:/ { print $2 }'
}

report() {
    read_user_state
    printf 'work=%s\nprivate=%s\nregular=%s\nmax=%s\nswitch=%s\n' \
        "$(get_restriction no_add_managed_profile)" \
        "$(get_restriction no_add_private_profile)" \
        "$(get_restriction no_add_user)" \
        "$(maximum_users)" "$(settings get global user_switcher_enabled)"
    printf '%s\n' "$users" | awk '/^Can add private profile:/ {print "private_ready=" $NF}'
    printf '%s\n' "$users" | awk '/^  Supports switchable users:/ {print "switchable=" $NF}'
    oem_private=$(cmd overlay lookup android android:bool/zz_moto_config_private_space_enabled 2>/dev/null || true)
    case "$oem_private" in true|false) printf 'private_oem=%s\n' "$oem_private" ;; esac
    for section in work private regular; do
        if [ -f "$state_dir/$section" ]; then
            printf '%s_changed=true\n' "$section"
        fi
    done
    guard_file=/data/system/profiletools_crash_guard.properties
    printf 'guard_checked=true\n'
    if [ -f "$guard_file" ] && [ -r "$guard_file" ]; then
        printf 'guard_present=true\n'
        while IFS= read -r guard_line || [ -n "$guard_line" ]; do
            case "$guard_line" in
                ''|'#'*|'!'*) continue ;;
                *'='*)
                    guard_key=${guard_line%%=*}
                    guard_val=${guard_line#*=}
                    case "$guard_key" in
                        moduleVersion|fingerprint|strikes|disabled|resetEpoch)
                            printf 'guard_prop_%s=%s\n' "$guard_key" "$guard_val"
                            ;;
                    esac
                    ;;
            esac
        done < "$guard_file"
    else
        printf 'guard_present=false\n'
    fi
}

[ "$action" != status ] || { report; exit 0; }

# Scope changes to this tool's intended setup. Keep actual administrator policies in force.
owners=$(dpm list-owners)
printf '%s\n' "$owners" | grep -Eq '^User +0: admin=com\.rosan\.dhizuku/[^,]+,DeviceOwner([, ]|$)' ||
    fail owner
read_user_state
umask 077
mkdir -p "$state_dir"

case "$action" in
    work_enable|work_restore) section=work; restriction=no_add_managed_profile ;;
    private_enable|private_restore) section=private; restriction=no_add_private_profile ;;
    regular_enable|regular_restore) section=regular; restriction=no_add_user ;;
    *) fail action ;;
esac
snapshot="$state_dir/$section"
capacity="$state_dir/capacity"

require_base_only() {
    effective=$(get_restriction "$restriction")
    case "$effective" in
        false) ;;
        true)
            is_base_restricted "$restriction" || fail admin
            if printf '%s\n' "$users" | awk -v key="$restriction" '
                /^  UserInfo\{0:/ { owner = 1; next }
                /^  UserInfo\{/ { owner = 0; in_policy = 0 }
                /^    Device policy restrictions:$/ && owner { in_policy = 1; next }
                /^    Effective restrictions:$/ { in_policy = 0 }
                /^  Device policy global restrictions:$/ { in_policy = 1; next }
                /^  Guest restrictions:$/ { in_policy = 0 }
                in_policy && $1 == key { found = 1 }
                END { exit !found }
            '; then fail admin; fi
            ;;
        *) fail unreadable ;;
    esac
}

set_property() {
    name=$1
    desired=$2
    [ "$(getprop "$name")" != "$desired" ] || return 0
    if [ -z "$desired" ]; then
        "$property_tool" --delete "$name"
    else
        "$property_tool" -n "$name" "$desired"
    fi
    [ "$(getprop "$name")" = "$desired" ] || fail verify
}

find_property_tool() {
    property_tool=$(command -v resetprop || true)
    if [ -z "$property_tool" ]; then
        for candidate in /data/adb/ksu/bin/resetprop /data/adb/magisk/resetprop; do
            if [ -x "$candidate" ]; then property_tool=$candidate; break; fi
        done
    fi
    [ -n "$property_tool" ] || fail resetprop
}


ensure_capacity() {
    max=$(maximum_users)
    case "$max" in ''|*[!0-9]*) fail unreadable ;; esac
    [ "$max" -lt 2 ] || return 0
    find_property_tool
    if [ ! -f "$capacity" ]; then
        getprop fw.max_users > "$capacity.tmp"
        mv "$capacity.tmp" "$capacity"
    fi
    set_property fw.max_users 4
    [ "$(maximum_users)" -ge 2 ] || fail verify
}

restore_capacity_if_unused() {
    [ -f "$capacity" ] && [ ! -f "$state_dir/private" ] && [ ! -f "$state_dir/regular" ] || return 0
    find_property_tool
    set_property fw.max_users "$(cat "$capacity")"
    rm -f "$capacity"
}

case "$action" in
    *_enable)
        require_base_only
        original_restriction=0
        if is_base_restricted "$restriction"; then original_restriction=1; fi
        if [ "$section" = regular ]; then
            find_property_tool
            if [ ! -f "$snapshot" ]; then
                printf '%s\n' "$original_restriction" "$(getprop fw.max_users)" \
                    "$(getprop fw.show_multiuserui)" "$(settings get global user_switcher_enabled)" > "$snapshot.tmp"
                mv "$snapshot.tmp" "$snapshot"
            fi
            ensure_capacity
            set_property fw.show_multiuserui true
            settings put global user_switcher_enabled 1
            [ "$(maximum_users)" -ge 2 ] || fail verify
            [ "$(settings get global user_switcher_enabled)" = 1 ] || fail verify
        elif [ ! -f "$snapshot" ] && { [ "$original_restriction" = 1 ] || [ "$section" = private ]; }; then
            printf '%s\n' "$original_restriction" > "$snapshot.tmp"
            mv "$snapshot.tmp" "$snapshot"
        fi
        if [ "$section" = private ]; then ensure_capacity; fi
        if [ "$original_restriction" = 1 ]; then set_restriction "$restriction" 0; fi
        [ "$(get_restriction "$restriction")" = false ] || fail admin
        ;;
    *_restore)
        [ -f "$snapshot" ] || fail snapshot
        IFS= read -r original_restriction < "$snapshot"
        case "$original_restriction" in 0|1) ;; *) fail unreadable ;; esac
        case "$section" in
            private)
                if printf '%s\n' "$users" | grep -Eq '^    Type: android\.os\.usertype\.profile\.PRIVATE$'; then
                    fail private_exists
                fi
                ;;
            regular)
                if [ "$(printf '%s\n' "$users" | awk '/^    Type: android\.os\.usertype\.full\./ {n++} END {print n+0}')" -gt 1 ]; then
                    fail users_exist
                fi
                find_property_tool
                # Import the snapshot from versions that stored the user limit in this record.
                if [ ! -f "$capacity" ] && [ "$(getprop fw.max_users)" != "$(sed -n '2p' "$snapshot")" ]; then
                    sed -n '2p' "$snapshot" > "$capacity.tmp"
                    mv "$capacity.tmp" "$capacity"
                fi
                set_property fw.show_multiuserui "$(sed -n '3p' "$snapshot")"
                original_switch=$(sed -n '4p' "$snapshot")
                if [ "$original_switch" = null ]; then
                    settings delete global user_switcher_enabled >/dev/null
                else
                    settings put global user_switcher_enabled "$original_switch"
                fi
                [ "$(settings get global user_switcher_enabled)" = "$original_switch" ] || fail verify
                ;;
        esac
        set_restriction "$restriction" "$original_restriction"
        read_user_state
        if [ "$original_restriction" = 1 ]; then
            is_base_restricted "$restriction" || fail verify
        else
            if is_base_restricted "$restriction"; then fail verify; fi
        fi
        rm -f "$snapshot"
        restore_capacity_if_unused
        ;;
esac

report
