#!/bin/sh
# Runs once after Nextcloud installation (docker entrypoint hook).
set -e
php occ app:install assistant || php occ app:enable assistant
rm -rf custom_apps/testing && cp -r /opt/testing-app custom_apps/testing && chown -R www-data: custom_apps/testing
php occ app:enable testing
php occ config:system:set allow_local_remote_servers --value=true --type=boolean
OC_PASS=Assistant-Test-2026! php occ user:add --password-from-env --display-name="Test User" testuser || true
