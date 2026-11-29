const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const { spawnSync } = require('node:child_process');
const root = path.resolve(__dirname, '..');
const output = fs.mkdtempSync(path.join(os.tmpdir(), 'yoo-redpacket-logging-tests-'));
const logger = 'app/src/main/java/dev/yoo/hooks/items/payment/core/RedPacketLogger.java';
function run(command, args) {
    const result = spawnSync(command, args, { cwd: root, encoding: 'utf8', timeout: 60000 });
    process.stdout.write(result.stdout || '');
    process.stderr.write(result.stderr || '');
    if (result.error || result.status !== 0) throw result.error || new Error('日志回归失败：' + result.status);
}
try {
    const compatDir = path.join(output, 'dev', 'yoo', 'compat', 'xposed');
    fs.mkdirSync(compatDir, { recursive: true });
    fs.writeFileSync(path.join(compatDir, 'XposedBridge.java'), `package dev.yoo.compat.xposed;
public final class XposedBridge {
    public static void log(Throwable error) { de.robv.android.xposed.XposedBridge.log(error); }
}
`);
    run(process.env.JAVAC || 'javac', ['-encoding', 'UTF-8', '-d', output,
        'scripts/tests/redpacket_logging/XposedBridge.java',
        path.join(output, 'dev/yoo/compat/xposed/XposedBridge.java'),
        'scripts/tests/redpacket_logging/LoggerRegression.java',
        'app/src/main/java/dev/yoo/product/YooIdentity.java',
        'app/src/main/java/dev/yoo/utils/HLog.java',
        ...(fs.existsSync(path.join(root, logger)) ? [logger] : [])]);
    run(process.env.JAVA || 'java', ['-cp', output, 'dev.yoo.hooks.items.payment.core.LoggerRegression']);
} finally {
    fs.rmSync(output, { recursive: true, force: true });
}
