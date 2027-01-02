#!/bin/sh
set -eu

# 端末のコマンドを一切使用せず、各回を独立したシェルで実行する。
script=$1
sandbox=$(mktemp -d)
trap 'rm -rf "$sandbox"' EXIT
export sandbox
state="$sandbox/restore"
mkdir "$state"
cat > "$sandbox/runner" <<'MOCK'
id() { echo 0; }
am() {
    if [ "$1" = get-current-user ]; then echo 0
    else echo "$*" >> "$sandbox/writes"; fi
}
dpm() { echo 'User 0: admin=com.rosan.dhizuku/.Admin,DeviceOwner'; }
dumpsys() {
    echo dump >> "$sandbox/dumps"
    if [ -e "$sandbox/cut_second" ] && [ "$(wc -l < "$sandbox/dumps")" -eq 2 ]; then
        echo 'Users:'
        return
    fi
    cat "$sandbox/users"
}
pm() {
    case "$1" in
        get-max-users)
            cat "$sandbox/max"
            [ ! -e "$sandbox/pm_error" ]
            ;;
        get-user-restriction)
            echo false
            [ ! -e "$sandbox/restriction_error" ]
            ;;
        set-user-restriction) echo "$*" >> "$sandbox/writes" ;;
        *) return 1 ;;
    esac
}
settings() {
    case "$1" in
        get) cat "$sandbox/switch" ;;
        put) echo "$4" > "$sandbox/switch" ;;
        delete) echo null > "$sandbox/switch" ;;
        *) return 1 ;;
    esac
}
cmd() { return 1; }
getprop() { cat "$sandbox/$1"; }
resetprop() {
    echo "$*" >> "$sandbox/writes"
    if [ -e "$sandbox/reset_error" ]; then return 1; fi
    echo "${3-}" > "$sandbox/$2"
}
MOCK
sed 's|guard_file=/data/system/.*|guard_file="$sandbox/guard"|' "$script" >> "$sandbox/runner"

run_action() {
    : > "$sandbox/dumps"
    : > "$sandbox/writes"
    sh "$sandbox/runner" "$1" "$state" > "$sandbox/result"
}

expect_error() {
    if run_action "$1"; then echo "予期しない成功: $1"; exit 1; fi
    grep -qx "ERROR=$2" "$sandbox/result"
}

cat > "$sandbox/owner" <<'DUMP'
Current user: 0

Users:
  UserInfo{0:Owner:13} serialNo=0
    Type: android.os.usertype.full.SYSTEM
    Restrictions:
      <none>
    Device policy restrictions:
      <none>
    Effective restrictions:
      <none>
DUMP
cat > "$sandbox/end" <<'DUMP'
Device properties:
  Device policy global restrictions:
    <none>
  Guest restrictions:
    <none>
  Supports switchable users: true
User types version: 1
User types (1 types):
    android.os.usertype.full.SYSTEM:
DUMP
complete_dump() {
    cat "$sandbox/owner" "$sandbox/end" > "$sandbox/users"
}

complete_dump
echo 'Maximum supported switchable users: 4' > "$sandbox/max"
echo 1 > "$sandbox/switch"
echo true > "$sandbox/fw.show_multiuserui"
echo 4 > "$sandbox/fw.max_users"
run_action status
grep -qx 'max=4' "$sandbox/result"
grep -qx 'secure_folder_exists=false' "$sandbox/result"
grep -qx 'private_ready=unknown' "$sandbox/result"
grep -qx 'guard_status=missing' "$sandbox/result"
{
    cat "$sandbox/owner"
    echo '  UserInfo{150:Secure Folder:61010} serialNo=150 parentId=0'
    echo '    Type: android.os.usertype.profile.PRIVATE'
    echo '    Flags: 397328 (INITIALIZED|PROFILE|SECURE_FOLDER)'
    cat "$sandbox/end"
} > "$sandbox/users"
run_action status
grep -qx 'secure_folder_exists=true' "$sandbox/result"
run_action secure_folder_refresh
grep -qx 'force-stop --user 0 com.samsung.knox.securefolder' "$sandbox/writes"
grep -qx 'operation_done=true' "$sandbox/result"
complete_dump
mkdir "$sandbox/guard"
run_action status
grep -qx 'guard_status=unreadable' "$sandbox/result"
rmdir "$sandbox/guard"
echo 'broken' > "$sandbox/guard"
run_action status
grep -qx 'guard_status=invalid' "$sandbox/result"
rm "$sandbox/guard"
for ready in true false; do
    complete_dump
    echo "Can add private profile: $ready" >> "$sandbox/users"
    run_action status
    grep -qx "private_ready=$ready" "$sandbox/result"
done

echo 'Maximum supported users: 2' > "$sandbox/max"
run_action status
grep -qx 'max=2' "$sandbox/result"
for failure in pm_error restriction_error; do
    touch "$sandbox/$failure"
    expect_error status unreadable
    rm "$sandbox/$failure"
done
for limit in '' 'Maximum supported users: 0' 'Maximum supported switchable users: -1' 'Maximum supported users: 2 users'; do
    echo "$limit" > "$sandbox/max"
    expect_error status unreadable
    expect_error private_enable unreadable
    [ ! -f "$state/private" ] && [ ! -s "$sandbox/writes" ] || exit 1
done
echo 'Maximum supported switchable users: 4' > "$sandbox/max"
echo 0 > "$state/private"
for mode in timeout cut missing_type missing_restrictions missing_header; do
    case "$mode" in
        timeout) complete_dump; echo '*** SERVICE DUMP TIMEOUT EXPIRED ***' >> "$sandbox/users" ;;
        cut) cp "$sandbox/owner" "$sandbox/users" ;;
        missing_type)
            { cat "$sandbox/owner"; echo '  UserInfo{10:Other:10}'; cat "$sandbox/end"; } > "$sandbox/users"
            ;;
        missing_restrictions) sed '/^    Restrictions:$/d' "$sandbox/owner" "$sandbox/end" > "$sandbox/users" ;;
        missing_header) sed '/^Users:$/d' "$sandbox/owner" "$sandbox/end" > "$sandbox/users" ;;
    esac
    expect_error private_restore unreadable
    [ -f "$state/private" ] && [ ! -s "$sandbox/writes" ] || exit 1
done
for type in profile.PRIVATE full.SECONDARY; do
    {
        cat "$sandbox/owner"
        echo '  UserInfo{10:Other:10}'
        echo "    Type: android.os.usertype.$type"
        cat "$sandbox/end"
    } > "$sandbox/users"
    case "$type" in
        profile.PRIVATE) expect_error private_restore private_exists ;;
        full.SECONDARY)
            printf '0\n4\ntrue\n1\n' > "$state/regular"
            expect_error regular_restore users_exist
            rm "$state/regular"
            ;;
    esac
done

complete_dump
echo 1 > "$state/capacity"
touch "$sandbox/reset_error"
expect_error private_restore verify
[ -f "$state/private" ] && [ -f "$state/capacity" ] || exit 1
rm "$sandbox/reset_error"
touch "$sandbox/cut_second"
expect_error private_restore unreadable
[ -f "$state/private" ] && [ -f "$state/capacity" ] || exit 1
rm "$sandbox/cut_second"
run_action private_restore
[ ! -f "$state/private" ] && [ ! -f "$state/capacity" ] || exit 1
[ "$(wc -l < "$sandbox/dumps")" -eq 2 ]
grep -qx 'operation_done=true' "$sandbox/result"
grep -qx 'report_done=true' "$sandbox/result"

# このアプリが変更していない設定は、利用者が後から変更しても元に戻さない。
run_action regular_enable
grep -qx 'version=2' "$state/regular"
grep -qx 'capacity_changed=0' "$state/regular"
grep -qx 'ui=keep' "$state/regular"
echo 8 > "$sandbox/fw.max_users"
echo false > "$sandbox/fw.show_multiuserui"
echo 0 > "$sandbox/switch"
run_action regular_restore
grep -qx 8 "$sandbox/fw.max_users"
grep -qx false "$sandbox/fw.show_multiuserui"
grep -qx 0 "$sandbox/switch"
[ ! -s "$sandbox/writes" ]

# 旧形式のみを移行する。別の利用者が残っている場合は最後の復元まで共有上限を保持する。
echo 4 > "$sandbox/fw.max_users"
printf '0\n1\nfalse\n0\n' > "$state/regular"
echo 0 > "$state/private"
run_action regular_restore
grep -qx 4 "$sandbox/fw.max_users"
grep -qx 1 "$state/capacity"
run_action private_restore
grep -qx 1 "$sandbox/fw.max_users"

run_action work_restore
grep -qx 'operation_done=true' "$sandbox/result"
[ ! -s "$sandbox/writes" ]
touch "$sandbox/restriction_error"
expect_error work_restore unreadable
grep -qx 'operation_done=true' "$sandbox/result"
if grep -q report_done "$sandbox/result"; then exit 1; fi
