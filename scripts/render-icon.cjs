// Export the marketplace PNG (512×512, transparent rounded corners) from artwork/icon.svg.
// Requires rsvg-convert (librsvg) on PATH; no npm dependencies.
const { execFileSync } = require('node:child_process');
const path = require('node:path');
const root = path.resolve(__dirname, '..');
execFileSync('rsvg-convert', [
  '-w', '512', '-h', '512',
  '-o', path.join(root, 'marketplace/ic_launcher.png'),
  path.join(root, 'artwork/icon.svg'),
], { stdio: 'inherit' });
