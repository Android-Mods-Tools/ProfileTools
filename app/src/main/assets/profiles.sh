#!/system/bin/sh
set -eu

action=$1
state_dir=$2

fail() {
    printf 'ERROR=%s\n' "$1"
    exit 1
}

uid=$(id -u) || fail root
[ "$uid" = 0 ] || fail root
current_user=$(am get-current-user) || fail unreadable
[ "$current_user" = 0 ] || fail primary

get_restriction() {
    value=$(pm get-user-restriction --user 0 "$1") || return 1
    case "$value" in true|false) printf '%s\n' "$value" ;; *) return 1 ;; esac
}

get_switch() {
    value=$(settings get global user_switcher_enabled) || return 1
    case "$value" in null|0|1) printf '%s\n' "$value" ;; *) return 1 ;; esac
}

maximum_users() {
    output=$(pm get-max-users) || return 1
    printf '%s\n' "$output" | awk '
        NR == 1 && /^Maximum supported (switchable )?users:[[:space:]]+[1-9][0-9]*[[:space:]]*$/ {
            if ($NF + 0 <= 2147483647) limit = $NF
        }
        END { if (NR != 1 || !limit) exit 1; print limit }
    '
}

# タイムアウトでも終了値が 0 になる。各ユーザーと一覧の終端を確認してから判定に使う。
read_user_state() {
    users=$(dumpsys user 2>&1) || fail unreadable
    parsed=$(printf '%s\n' "$users" | awk '
        BEGIN { ready = "unknown" }
        toupper($0) ~ /DUMP[[:space:]]+TIMEOUT|TIMED OUT|DUMP (FAILED|ABORTED)|TIMEOUT EXPIRED/ { exit 1 }
        /^Users:$/ { if (header++) exit 1; next }
        /^  UserInfo/ {
            if (!header || endUsers || (count && !typed) || $0 !~ /^  UserInfo\{[0-9]+:.*\}/) exit 1
            id = $0
            sub(/^  UserInfo\{/, "", id)
            sub(/:.*/, "", id)
            if (seen[id]++) exit 1
            owner = (id == "0")
            count++
            typed = inBase = policy = 0
            next
        }
        /^    Type:/ && !endUsers {
            if (!count || typed++ || NF != 2 || $2 !~ /^android\.os\.usertype\.[a-z]+\.[A-Za-z0-9_]+$/) exit 1
            if ($2 == "android.os.usertype.profile.PRIVATE") privateExists = 1
            if (!owner && $2 ~ /^android\.os\.usertype\.full\./) extraUsers = 1
            next
        }
        !owner && /^    Flags:/ && $0 ~ /[|(]SECURE_FOLDER[|)]/ { secureFolderExists = 1 }
        owner && /^    Restrictions:$/ { if (!typed || restrictions++) exit 1; inBase = 1; next }
        owner && /^    Device policy restrictions:$/ { if (!inBase) exit 1; inBase = 0; policy = 1; next }
        owner && /^    Effective restrictions:$/ { if (!policy) exit 1; policy = 0; complete = 1; next }
        /^Device properties:$/ {
            if (!complete || !typed || endUsers++) exit 1
            owner = 0
            next
        }
        /^  Device policy global restrictions:$/ && endUsers { policy = global = 1; next }
        /^  Guest restrictions:$/ && global { policy = 0; guest = 1; next }
        (inBase || policy) && $1 ~ /^no_add_(managed_profile|private_profile|user)$/ {
            print (inBase ? "base=" : "policy=") $1
        }
        /^  Supports switchable users:/ {
            if (!guest || switchable || $0 !~ /: (true|false)$/) exit 1
            switchable = $NF
        }
        /^Can add private profile:/ {
            if (ready != "unknown" || $0 !~ /: (true|false)$/) exit 1
            ready = $NF
        }
        /^User types \([0-9]+ types\):$/ && switchable { footer = 1 }
        END {
            if (!header || !restrictions || !endUsers || !footer) exit 1
            if (privateExists) print "private_exists"
            print "secure_folder_exists=" (secureFolderExists ? "true" : "false")
            if (extraUsers) print "users_exist"
            print "private_ready=" ready
            print "switchable=" switchable
        }
    ') || fail unreadable
}

has_field() {
    printf '%s\n' "$parsed" | grep -Fqx "$1"
}

report_guard() {
    guard_file=/data/system/profiletools_crash_guard.properties
    if [ ! -e "$guard_file" ] && [ -x "${guard_file%/*}" ]; then
        printf 'guard_status=missing\n'
        return
    fi
    if [ ! -f "$guard_file" ] || [ ! -r "$guard_file" ] || ! properties=$(cat "$guard_file" 2>/dev/null); then
        printf 'guard_status=unreadable\n'
        return
    fi
    if ! guard_fields=$(printf '%s\n' "$properties" | awk -F= '
        /^($|#|!)/ { next }
        {
            if (NF < 2 || seen[$1]++) exit 1
            if ($1 ~ /^(moduleVersion|fingerprint|strikes|disabled|resetEpoch|attemptId|lastAttemptAtMs|windowStartAtMs)$/)
                print "guard_prop_" $0
        }
    '); then
        printf 'guard_status=invalid\n'
        return
    fi
    printf 'guard_status=present\n%s\n' "$guard_fields"
}

report() {
    work=$(get_restriction no_add_managed_profile) || fail unreadable
    private=$(get_restriction no_add_private_profile) || fail unreadable
    regular=$(get_restriction no_add_user) || fail unreadable
    max=$(maximum_users) || fail unreadable
    switch=$(get_switch) || fail unreadable
    printf 'work=%s\nprivate=%s\nregular=%s\nmax=%s\nswitch=%s\n' "$work" "$private" "$regular" "$max" "$switch"
    printf '%s\n' "$parsed" | grep -E '^(private_ready|switchable)='
    printf '%s\n' "$parsed" | grep -E '^secure_folder_exists='
    if [ "$(getprop ro.product.manufacturer | tr '[:upper:]' '[:lower:]')" = samsung ]; then
        if pm path --user 0 com.sec.android.app.samsungapps >/dev/null 2>&1; then
            printf 'galaxy_store_installed=true\n'
            if store_visible; then
                printf 'galaxy_store_visible=true\n'
            else
                printf 'galaxy_store_visible=false\n'
            fi
        else
            printf 'galaxy_store_installed=false\n'
        fi
    fi
    if oem=$(cmd overlay lookup android android:bool/zz_moto_config_private_space_enabled 2>/dev/null); then
        case "$oem" in true|false) printf 'private_oem=%s\n' "$oem" ;; esac
    fi
    for item in work private regular; do
        if [ -f "$state_dir/$item" ]; then
            printf '%s_changed=true\n' "$item"
        fi
    done
    report_guard
    printf 'report_done=true\n'
}

store_visible() {
    cmd package query-activities --user 0 -a android.intent.action.MAIN \
        -c android.intent.category.LAUNCHER -p com.sec.android.app.samsungapps 2>/dev/null |
        grep -Fq 'com.sec.android.app.samsungapps.SamsungAppsMainActivity'
}

read_user_state
[ "$action" != status ] || { report; exit 0; }

if [ "$action" = secure_folder_refresh ]; then
    am force-stop --user 0 com.samsung.knox.securefolder >/dev/null || fail restart
    printf 'operation_done=true\n'
    report
    exit 0
fi

case "$action" in
    galaxy_store_show|galaxy_store_restore)
        [ "$(getprop ro.product.manufacturer | tr '[:upper:]' '[:lower:]')" = samsung ] || fail action
        pm path --user 0 com.sec.android.app.samsungapps >/dev/null 2>&1 || fail store_missing
        if [ "$action" = galaxy_store_show ]; then
            pm enable --user 0 com.sec.android.app.samsungapps/.SamsungAppsMainActivity >/dev/null || fail verify
            sleep 1
            store_visible || fail store_policy
        else
            pm disable --user 0 com.sec.android.app.samsungapps/.SamsungAppsMainActivity >/dev/null || fail verify
            sleep 1
            if store_visible; then fail verify; fi
        fi
        printf 'operation_done=true\n'
        report
        exit 0
        ;;
esac

case "$action" in
    work_enable|work_restore) section=work; restriction=no_add_managed_profile ;;
    private_enable|private_restore) section=private; restriction=no_add_private_profile ;;
    regular_enable|regular_restore) section=regular; restriction=no_add_user ;;
    *) fail action ;;
esac
snapshot="$state_dir/$section"
capacity="$state_dir/capacity"

# 保存済み要求だけが残った場合は端末の設定を変更せずに解除できる。
if [ "$action" = work_restore ] && [ ! -e "$snapshot" ]; then
    printf 'operation_done=true\n'
    report
    exit 0
fi

owners=$(dpm list-owners) || fail unreadable
printf '%s\n' "$owners" | grep -Eq '^User +0: admin=com\.rosan\.dhizuku/[^,]+,DeviceOwner([, ]|$)' ||
    fail owner
umask 077
mkdir -p "$state_dir"
max=$(maximum_users) || fail unreadable

find_property_tool() {
    property_tool=$(command -v resetprop || true)
    if [ -z "$property_tool" ]; then
        for candidate in /data/adb/ksu/bin/resetprop /data/adb/magisk/resetprop; do
            if [ -x "$candidate" ]; then property_tool=$candidate; break; fi
        done
    fi
    [ -n "$property_tool" ] || fail resetprop
}

set_property() {
    current=$(getprop "$1") || fail unreadable
    [ "$current" != "$2" ] || return 0
    find_property_tool
    if [ -z "$2" ]; then
        "$property_tool" --delete "$1" || fail verify
    else
        "$property_tool" -n "$1" "$2" || fail verify
    fi
    actual=$(getprop "$1") || fail verify
    [ "$actual" = "$2" ] || fail verify
}

# keep は未変更を表す。空文字（元のプロパティなし）とは区別する。
saved_restriction=keep
saved_ui=keep
saved_switch=keep
capacity_changed=0

save_snapshot() {
    printf 'version=2\nrestriction=%s\nui=%s\nswitch=%s\ncapacity_changed=%s\n' \
        "$saved_restriction" "$saved_ui" "$saved_switch" "$capacity_changed" > "$snapshot.tmp"
    mv "$snapshot.tmp" "$snapshot"
}

load_snapshot() {
    {
        IFS= read -r first || fail snapshot
        case "$first" in
            version=2)
                IFS= read -r line || fail snapshot
                case "$line" in restriction=*) saved_restriction=${line#*=} ;; *) fail snapshot ;; esac
                IFS= read -r line || fail snapshot
                case "$line" in ui=*) saved_ui=${line#*=} ;; *) fail snapshot ;; esac
                IFS= read -r line || fail snapshot
                case "$line" in switch=*) saved_switch=${line#*=} ;; *) fail snapshot ;; esac
                IFS= read -r line || fail snapshot
                case "$line" in capacity_changed=[01]) capacity_changed=${line#*=} ;; *) fail snapshot ;; esac
                ;;
            0|1)
                saved_restriction=$first
                if [ "$section" = regular ]; then
                    IFS= read -r legacy_max || fail snapshot
                    IFS= read -r saved_ui || fail snapshot
                    IFS= read -r saved_switch || fail snapshot
                fi
                ;;
            *) fail snapshot ;;
        esac
        extra=
        if IFS= read -r extra || [ -n "$extra" ]; then fail snapshot; fi
    } < "$snapshot"
    case "$saved_restriction" in 0|1|keep) ;; *) fail snapshot ;; esac
    case "$saved_ui" in ''|keep|true|false|0|1|y|n|yes|no|on|off) ;; *) fail snapshot ;; esac
    case "$saved_switch" in 0|1|null|keep) ;; *) fail snapshot ;; esac
    if [ "$section" != regular ] && [ "$saved_ui:$saved_switch" != keep:keep ]; then fail snapshot; fi
    # 旧4行形式で上限引き上げの痕跡がある場合だけ、共有の記録へ移行する。
    if [ "$first" != version=2 ] && [ "$section" = regular ] && [ ! -e "$capacity" ]; then
        current_max=$(getprop fw.max_users) || fail unreadable
        case "$legacy_max:$current_max" in
            :4|1:4)
                printf '%s\n' "$legacy_max" > "$capacity.tmp"
                mv "$capacity.tmp" "$capacity"
                capacity_changed=1
                ;;
        esac
    fi
}

ensure_capacity() {
    [ "$max" -lt 2 ] || return 0
    if [ ! -f "$capacity" ]; then
        original_max=$(getprop fw.max_users) || fail unreadable
        case "$original_max" in *[!0-9]*) fail unreadable ;; esac
        printf '%s\n' "$original_max" > "$capacity.tmp"
        mv "$capacity.tmp" "$capacity"
    fi
    set_property fw.max_users 4
    max=$(maximum_users) || fail verify
    [ "$max" -ge 2 ] || fail verify
}

restore_capacity_if_unused() {
    [ -f "$capacity" ] || return 0
    case "$section" in
        private) [ ! -f "$state_dir/regular" ] || return 0 ;;
        regular) [ ! -f "$state_dir/private" ] || return 0 ;;
        *) return 0 ;;
    esac
    {
        IFS= read -r original_max || fail snapshot
        extra=
        if IFS= read -r extra || [ -n "$extra" ]; then fail snapshot; fi
    } < "$capacity"
    case "$original_max" in *[!0-9]*) fail snapshot ;; esac
    set_property fw.max_users "$original_max"
    restored_max=$(maximum_users) || fail verify
    capacity_restored=1
}

case "$action" in
    *_enable)
        effective=$(get_restriction "$restriction") || fail unreadable
        if [ "$effective" = true ]; then
            has_field "base=$restriction" || fail admin
            if has_field "policy=$restriction"; then fail admin; fi
        fi
        if [ -f "$snapshot" ]; then load_snapshot; fi
        if has_field "base=$restriction"; then saved_restriction=1; fi
        if [ "$section" = regular ]; then
            ui=$(getprop fw.show_multiuserui) || fail unreadable
            case "$ui" in ''|true|false|0|1|y|n|yes|no|on|off) ;; *) fail unreadable ;; esac
            switch=$(get_switch) || fail unreadable
            if [ "$ui" != true ] && [ "$saved_ui" = keep ]; then saved_ui=$ui; fi
            if [ "$switch" != 1 ] && [ "$saved_switch" = keep ]; then saved_switch=$switch; fi
        fi
        if [ "$section" != work ] && [ "$max" -lt 2 ]; then capacity_changed=1; fi
        if [ "$section" != work ] || [ "$saved_restriction" != keep ]; then save_snapshot; fi
        if [ "$section" != work ]; then ensure_capacity; fi
        if [ "$section" = regular ]; then
            set_property fw.show_multiuserui true
            if [ "$switch" != 1 ]; then settings put global user_switcher_enabled 1 || fail verify; fi
            actual_switch=$(get_switch) || fail verify
            [ "$actual_switch" = 1 ] || fail verify
        fi
        if has_field "base=$restriction"; then
            pm set-user-restriction --user 0 "$restriction" 0 || fail verify
        fi
        actual_restriction=$(get_restriction "$restriction") || fail verify
        [ "$actual_restriction" = false ] || fail admin
        printf 'operation_done=true\n'
        read_user_state
        ;;
    *_restore)
        [ -f "$snapshot" ] || fail snapshot
        case "$section" in
            private) if has_field private_exists; then fail private_exists; fi ;;
            regular) if has_field users_exist; then fail users_exist; fi ;;
        esac
        load_snapshot
        if [ "$saved_ui" != keep ]; then set_property fw.show_multiuserui "$saved_ui"; fi
        if [ "$saved_switch" != keep ]; then
            if [ "$saved_switch" = null ]; then
                settings delete global user_switcher_enabled >/dev/null || fail verify
            else
                settings put global user_switcher_enabled "$saved_switch" || fail verify
            fi
            actual_switch=$(get_switch) || fail verify
            [ "$actual_switch" = "$saved_switch" ] || fail verify
        fi
        if [ "$saved_restriction" != keep ]; then
            pm set-user-restriction --user 0 "$restriction" "$saved_restriction" || fail verify
        fi
        capacity_restored=0
        restore_capacity_if_unused
        read_user_state
        if [ "$saved_restriction" = 1 ]; then
            has_field "base=$restriction" || fail verify
        elif [ "$saved_restriction" = 0 ] && has_field "base=$restriction"; then
            fail verify
        fi
        # 復元と検証が完了するまでは再試行用の記録を残す。検証済みの一覧を表示にも使う。
        if [ "$capacity_restored" = 1 ]; then rm -f "$capacity"; fi
        rm -f "$snapshot"
        printf 'operation_done=true\n'
        ;;
esac

report
