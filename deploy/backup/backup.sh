#!/bin/bash
# Sao lưu database mỗi ngày, mã hóa rồi cất trên server. Do amimate-backup.timer gọi, chạy bằng root.
#   backup.sh         tạo bản mới, xóa bản quá 7 ngày
#   backup.sh alert   gửi email về hộp thư của nhóm khi sao lưu hỏng
# Server chỉ có backup-cert.pem để khóa. Chìa mở không nằm trên server.
set -euo pipefail
umask 077
cd "$(dirname "$0")"

ENV_FILE=${ENV_FILE:-../backend.env}
DIR=${BACKUP_DIR:-/var/backups/amimate}
IMAGE=postgres:18-alpine   # không được cũ hơn PostgreSQL trên Neon

value() { sed -n "s/^$1=//p" "$ENV_FILE" | head -1; }

if [ "${1:-}" = alert ]; then
    user=$(value MAIL_USERNAME)
    # Mật khẩu đi qua stdin, không hiện trong danh sách tiến trình.
    printf 'user = "%s:%s"\n' "$user" "$(value MAIL_PASSWORD)" | curl -sS --max-time 30 --config - \
        --url smtp://smtp.gmail.com:587 --ssl-reqd --mail-from "$user" --mail-rcpt "$user" \
        --upload-file <(printf 'From: AmiMate <%s>\r\nTo: <%s>\r\nSubject: AmiMate backup FAILED\r\nContent-Type: text/plain; charset=utf-8\r\n\r\n%s\r\n' \
            "$user" "$user" "Sao lưu database hôm nay bị lỗi. Xem trên server: sudo journalctl -u amimate-backup -n 50")
    exit
fi

url=$(value SPRING_DATASOURCE_URL)          # jdbc:postgresql://máy:cổng/tên?tham số
address=${url#jdbc:postgresql://}
address=${address%%\?*}
host=${address%%/*}
export PGHOST=${host%%:*} PGDATABASE=${address#*/} PGPORT=5432
case $host in *:*) PGPORT=${host##*:} ;; esac
export PGUSER PGPASSWORD PGSSLMODE=${PGSSLMODE:-require} PGCONNECT_TIMEOUT=30
PGUSER=$(value DB_USERNAME)
PGPASSWORD=$(value DB_PASSWORD)

mkdir -p "$DIR"
file="$DIR/amimate-$(date -u +%Y%m%d-%H%M%S).dump.cms"
trap 'rm -f "$file.part"' EXIT
# Dữ liệu chưa mã hóa chỉ đi qua đường ống, không ghi ra đĩa.
docker run --rm --memory 128m -e PGHOST -e PGPORT -e PGDATABASE -e PGUSER -e PGPASSWORD -e PGSSLMODE -e PGCONNECT_TIMEOUT \
    "$IMAGE" pg_dump --format=custom --no-owner --no-acl \
    | openssl cms -encrypt -binary -aes256 -outform DER -out "$file.part" backup-cert.pem
mv "$file.part" "$file"

# Chỉ xóa bản cũ khi đã có bản mới.
find "$DIR" -name 'amimate-*.dump.cms' -mtime +6 -delete
echo "Đã sao lưu $(basename "$file"), $(wc -c < "$file" | tr -d ' ') byte, đang giữ $(ls "$DIR" | wc -l | tr -d ' ') bản"
