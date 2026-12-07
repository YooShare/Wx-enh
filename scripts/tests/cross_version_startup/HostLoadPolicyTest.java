package dev.yoo.tests;

import dev.yoo.compat.HostLoadPolicy;

public final class HostLoadPolicyTest {
    private static int checks;
    private static void check(boolean value, String reason) {
        checks++;
        if (!value) throw new AssertionError(reason);
    }
    public static void main(String[] args) {
        check(HostLoadPolicy.knownProfile("8.0.78", 3180) != null, "78 known contract");
        check(HostLoadPolicy.knownProfile("8.0.80", 3220) != null, "80 known contract");
        check(HostLoadPolicy.knownProfile("8.0.78", 3220) == null, "profile mismatch remains unknown");
        check(HostLoadPolicy.knownProfile("9.0-beta", 4100) == null, "unknown is not declared verified");
        for (String version : new String[]{"8.0.49", "8.0.58", "8.0.66", "8.0.68", "8.0.72", "8.0.74", "8.0.76", "8.0.77", "8.0.78", "8.0.80", "9.0-beta"}) {
            check(HostLoadPolicy.isEligible("com.tencent.mm", "com.tencent.mm", true, version, 4000), "metadata qualifies " + version);
        }
        for (int index = 0; index <= 4; index++) {
            check(HostLoadPolicy.isEligible("com.tencent.mm", "com.tencent.mm:appbrand" + index, true, "8.1.0", 4000), "declared AppBrand " + index);
        }
        for (String process : new String[]{null, "", "com.tencent.mm:appbrand", "com.tencent.mm:appbrand5", "com.tencent.mm:push", "com.tencent.mm:tools", "com.tencent.mm.fake"}) {
            check(!HostLoadPolicy.isEligible("com.tencent.mm", process, true, "8.1.0", 4000), "deny unscoped process " + process);
        }
        for (String pkg : new String[]{null, "", "com.tencent.mm.fake", "com.tencent.mM"}) {
            check(!HostLoadPolicy.isEligible(pkg, "com.tencent.mm", true, "8.1.0", 4000), "exact package " + pkg);
        }
        check(!HostLoadPolicy.isEligible("com.tencent.mm", "com.tencent.mm", false, "8.1.0", 4000), "32 bit denied");
        for (String version : new String[]{null, "", "  "}) {
            check(!HostLoadPolicy.isEligible("com.tencent.mm", "com.tencent.mm", true, version, 4000), "missing version denied");
        }
        check(!HostLoadPolicy.hasVersionMetadata("8.1.0", 0), "zero code denied");
        check(!HostLoadPolicy.hasVersionMetadata("8.1.0", -1), "negative code denied");
        System.out.println("HostLoadPolicyTest: PASS " + checks + " assertions (synthetic identity metadata, not APK compatibility)");
    }
}
