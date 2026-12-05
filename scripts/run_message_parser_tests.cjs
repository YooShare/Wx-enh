// Compile the real Java AddMsg parser and Kotlin message models, without Gradle.
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const { spawnSync } = require('node:child_process');
const cache = process.argv[2] || path.join(os.homedir(), '.gradle/caches/modules-2/files-2.1');
function cachedDirectories(directory) {
    if (!fs.existsSync(directory)) return [];
    return fs.readdirSync(directory, {withFileTypes: true})
        .filter(entry => entry.isDirectory()).map(entry => entry.name).sort();
}
function cachedVersions(group, name) {
    return cachedDirectories(path.join(cache, group, name))
        .sort((a, b) => b.localeCompare(a, 'en', {numeric: true}));
}
function jar(group, name, version = null, required = true) {
    const versions = version ? [version] : cachedVersions(group, name);
    for (const current of versions) {
        const directory = path.join(cache, group, name, current);
        for (const hash of cachedDirectories(directory)) {
            // Exact artifact names exclude source/javadoc jars and classifiers.
            const candidate = path.join(directory, hash, name + '-' + current + '.jar');
            if (fs.existsSync(candidate) && fs.statSync(candidate).isFile()) return candidate;
        }
    }
    if (required) throw new Error('Missing cached dependency: ' + group + ':' + name
        + (version ? ':' + version : '') + '; this runner stays offline');
    return null;
}
function kotlinJars() {
    // Preserve the original 2.4.0 toolchain when cached, then use the same local
    // compiler discovery as the message-source runner. Never mix runtime stdlib
    // versions just because a newer stdlib happens to be available.
    const versions = [...new Set(['2.4.0', '2.4.20',
        ...cachedVersions('org.jetbrains.kotlin', 'kotlin-compiler-embeddable')])];
    for (const version of versions) {
        const compilerJar = jar('org.jetbrains.kotlin', 'kotlin-compiler-embeddable', version, false);
        const stdlib = jar('org.jetbrains.kotlin', 'kotlin-stdlib', version, false);
        if (!compilerJar || !stdlib) continue;
        const compiler = [compilerJar, stdlib];
        for (const name of ['kotlin-script-runtime', 'kotlin-reflect', 'kotlin-daemon-embeddable']) {
            const dependency = jar('org.jetbrains.kotlin', name, version, false)
                || jar('org.jetbrains.kotlin', name, null, false);
            if (dependency) compiler.push(dependency);
        }
        for (const [group, name] of [
            ['org.jetbrains.kotlinx', 'kotlinx-coroutines-core-jvm'],
            ['org.jetbrains.intellij.deps', 'trove4j'], ['org.jetbrains', 'annotations']
        ]) {
            const dependency = jar(group, name, null, false);
            if (dependency) compiler.push(dependency);
        }
        return {version, stdlib, compiler};
    }
    throw new Error('Missing cached Kotlin compiler with matching stdlib; this runner stays offline');
}
const {version: kotlinVersion, stdlib, compiler} = kotlinJars();
console.log('Offline cached Kotlin compiler/stdlib: ' + kotlinVersion);
const root = path.resolve(__dirname, '..');
const output = fs.mkdtempSync(path.join(os.tmpdir(), 'yoo-message-parser-tests-'));
const models = path.join(output, 'models.jar');
const java = process.env.JAVA || 'java';
function run(command, args) {
    const result = spawnSync(command, args, {cwd: root, encoding: 'utf8', timeout: 60000});
    process.stdout.write(result.stdout || '');
    process.stderr.write(result.stderr || '');
    if (result.error || result.status !== 0) throw result.error || new Error('JVM check failed: ' + result.status);
}
const source = 'app/src/main/java/dev/yoo/';
const tests = 'scripts/tests/message_parser/';
run(java, ['-Xmx256m', '-cp', compiler.join(path.delimiter), 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
    '-no-stdlib', '-no-reflect', '-classpath', stdlib, '-d', models,
    ...['WeChatMessage.kt', 'WeChatMessageTypes.kt', 'WeChatParsedMessage.kt']
        .map(file => source + 'hooks/api/model/' + file)]);
const classpath = [output, models, stdlib].join(path.delimiter);
run(process.env.JAVAC || 'javac', ['-cp', classpath, '-d', output,
    source + 'hooks/api/message/WeChatMessageParseApi.java',
    source + 'utils/XmlValueReader.java',
    source + 'hooks/items/payment/detect/RedPacketParser.java',
    'scripts/tests/redpacket_parser/MessageParserRegression.java',
    ...fs.readdirSync(path.join(root, tests)).filter(file => file.endsWith('.java')).map(file => tests + file)]);
run(java, ['-cp', classpath, 'dev.yoo.hooks.api.message.ParserRegression']);
run(java, ['-cp', classpath, 'dev.yoo.hooks.api.message.QuoteRegression']);
run(java, ['-cp', classpath, 'dev.yoo.hooks.items.payment.detect.MessageParserRegression']);
console.log('Test artifacts: ' + output);
