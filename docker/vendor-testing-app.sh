#!/usr/bin/env bash
# Vendors Nextcloud's "testing" app (fake AI providers) for one server major
# into docker/apps/testing-<major>, plus the extra fake providers in
# docker/extra-providers/ (headline, topics, reformulation), registered in the
# app and its static composer classmap.
#
# Usage: docker/vendor-testing-app.sh 35
set -euo pipefail
major=$1
cd "$(dirname "$0")"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

git clone -q --depth 1 --filter=blob:none --sparse -b "stable$major" https://github.com/nextcloud/server "$tmp/server"
git -C "$tmp/server" sparse-checkout set apps/testing

dest="apps/testing-$major"
rm -rf "$dest"
cp -r "$tmp/server/apps/testing" "$dest"
cp extra-providers/*.php "$dest/lib/TaskProcessing/"

python3 - "$dest" <<'PY'
import sys
dest = sys.argv[1]
names = ['FakeSimpleTextProvider', 'FakeTextToTextHeadlineProvider',
         'FakeTextToTextReformulationProvider', 'FakeTextToTextTopicsProvider']
registered = names[1:]  # FakeSimpleTextProvider is their abstract base class

app = f'{dest}/lib/AppInfo/Application.php'
s = open(app).read()
anchor = s.index('$context->registerTaskProcessingProvider(FakeOcrProvider::class);')
end = s.index('\n', anchor) + 1
s = s[:end] + ''.join(
    f'\t\t$context->registerTaskProcessingProvider(\\OCA\\Testing\\TaskProcessing\\{n}::class);\n' for n in registered
) + s[end:]
open(app, 'w').write(s)

for path, fmt in [
    ('composer/composer/autoload_classmap.php',
     "    'OCA\\\\Testing\\\\TaskProcessing\\\\{n}' => $baseDir . '/../lib/TaskProcessing/{n}.php',\n"),
    ('composer/composer/autoload_static.php',
     "        'OCA\\\\Testing\\\\TaskProcessing\\\\{n}' => __DIR__ . '/..' . '/../lib/TaskProcessing/{n}.php',\n"),
]:
    p = f'{dest}/{path}'
    s = open(p).read()
    i = s.index("TaskProcessing\\\\FakeOcrProvider'")
    j = s.index('\n', i) + 1
    s = s[:j] + ''.join(fmt.format(n=n) for n in names) + s[j:]
    open(p, 'w').write(s)
PY
echo "Vendored testing app for Nextcloud $major into $dest"
