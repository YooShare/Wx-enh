// Compile the actual production topbar helper with explicit JVM-only fixtures.
// No Gradle/dependency download, APK inspection, ART/Xposed or device UI testing.
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const crypto = require('node:crypto');
const { spawnSync } = require('node:child_process');

const root = path.resolve(__dirname, '..');
const production = 'app/src/main/java/dev/yoo/hooks/api/ui/SettingsTopBarEntry.java';
const fixtures = 'scripts/tests/settings_topbar';
const output = fs.mkdtempSync(path.join(os.tmpdir(), 'yoo-settings-topbar-tests-'));
const java = process.env.JAVA || 'java';
const javac = process.env.JAVAC || 'javac';

function run(command, args) {
    const result = spawnSync(command, args, {
        cwd: root, encoding: 'utf8', timeout: 60000, maxBuffer: 2 * 1024 * 1024,
    });
    process.stdout.write(result.stdout || '');
    process.stderr.write(result.stderr || '');
    if (result.error || result.status !== 0) {
        throw result.error || new Error('Settings topbar JVM check failed: ' + result.status);
    }
}

const fixtureSources = fs.readdirSync(path.join(root, fixtures)).sort()
    .filter(file => file.endsWith('.java')).map(file => path.join(fixtures, file));
if (fixtureSources.length !== 9) throw new Error('Unexpected fixture inventory: ' + fixtureSources.length);
const digest = crypto.createHash('sha256').update(fs.readFileSync(path.join(root, production))).digest('hex');
console.log('Production helper SHA-256: ' + digest);
console.log('Scope: real helper + 9 JVM fixture sources; no device verification.');
run(javac, ['-encoding', 'UTF-8', '-d', output, production, ...fixtureSources]);
run(java, ['-cp', output, 'dev.yoo.hooks.api.ui.SettingsTopBarRegression']);
console.log('Test artifacts: ' + output);
