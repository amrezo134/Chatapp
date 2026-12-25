#!/usr/bin/env bash
# اختصار قديم: بينشر أبك التطبيق بس (نفس scripts/publish-downloads.sh android).
exec "$(dirname "$0")/publish-downloads.sh" android "$@"
