#!/bin/sh
set -eu
# Configure PostgreSQL via PGHOST/PGPORT/PGDATABASE/PGUSER/PGPASSFILE.
# BACKUP_DIR must be a protected encrypted volume, outside the application static root.
: "${BACKUP_DIR:?Set encrypted backup directory}"
: "${ID_KEY_PATH:?Set signing key path}"
umask 077
stamp=$(date -u +%Y%m%dT%H%M%SZ)
destination="$BACKUP_DIR/$stamp"
mkdir -p "$destination"
pg_dump --format=custom --no-owner --file="$destination/database.dump"
cp "$ID_KEY_PATH" "$destination/signing.jwk"
if [ -f "$ID_KEY_PATH.next" ]; then cp "$ID_KEY_PATH.next" "$destination/signing.jwk.next"; fi
(cd "$destination" && sha256sum database.dump signing.jwk > SHA256SUMS && if [ -f signing.jwk.next ]; then sha256sum signing.jwk.next >> SHA256SUMS; fi)
# Policy for replication/retention belongs to the encrypted storage provider.
printf '%s\n' "Backup complete: $stamp"
