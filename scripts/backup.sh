#!/usr/bin/env bash
# Nightly Postgres backup for Rated Play ($0 production plan, docs/HOSTING.md).
# Usage (Oracle VM route):  ./scripts/backup.sh            (reads .env in repo root)
# Usage (managed Neon):     DB_URL='jdbc:postgresql://...' ./scripts/backup.sh
# Add to cron on the VM:  0 3 * * * /path/to/dummy-repo/scripts/backup.sh >> /var/log/ratedplay-backup.log 2>&1
# Restore drill (do this monthly, on a scratch database — never on prod):
#   pg_restore -d ratedplay_restore backup-YYYYMMDD-HHMMSS.dump
set -euo pipefail
cd "$(dirname "$0")/.."

BACKUP_DIR="${BACKUP_DIR:-./backups}"
mkdir -p "$BACKUP_DIR"
STAMP="$(date +%Y%m%d-%H%M%S)"
OUT="$BACKUP_DIR/backup-$STAMP.dump"

if [ -n "${DB_URL:-}" ]; then
  # Managed Postgres (Neon): DB_URL is a JDBC URL — convert to a libpq connection string.
  CONN="$(echo "$DB_URL" | sed -E 's#^jdbc:postgresql://##; s#\?sslmode=require# sslmode=require#; s#\?# #g')"
  pg_dump "$CONN" -Fc -f "$OUT"
else
  # Local / VM Postgres via docker compose.
  docker compose -f docker-compose.prod.yml exec -T postgres \
    pg_dump -U ratedplay -d ratedplay -Fc > "$OUT"
fi

# Keep the last 14 backups; older ones are deleted.
find "$BACKUP_DIR" -name 'backup-*.dump' -type f | sort | head -n -14 | xargs -r rm --
echo "Backup written: $OUT ($(du -h "$OUT" | cut -f1))"
