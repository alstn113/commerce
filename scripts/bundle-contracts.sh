#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."
mkdir -p build/contracts
temp_dir=$(mktemp -d build/contracts/.bundle.XXXXXX)
trap 'rm -rf "$temp_dir"' EXIT

redocly=(npx --yes @redocly/cli@2.87.0 bundle --ext json)
"${redocly[@]}" --output "$temp_dir/openapi" docs/contracts/openapi/*.yaml
"${redocly[@]}" --output "$temp_dir/asyncapi" docs/contracts/asyncapi/{catalog,coupon,notification,order}.yaml

node - "$temp_dir" <<'JS'
const fs = require('node:fs');
const path = require('node:path');
const directory = process.argv[2];

const specs = {};
for (const kind of ['openapi', 'asyncapi']) {
  const source = path.join(directory, kind);
  specs[kind] = {};
  for (const file of fs.readdirSync(source)) {
    specs[kind][path.basename(file, '.json')] = JSON.parse(fs.readFileSync(path.join(source, file), 'utf8'));
  }
}
fs.writeFileSync(path.join(directory, 'specs.js'), 'globalThis.contractSpecifications = ' + JSON.stringify(specs) + ';\n');
JS

mv "$temp_dir/specs.js" build/contracts/specs.js
echo '계약 명세를 묶었습니다. docs/contracts/index.html을 브라우저에서 여세요.'
