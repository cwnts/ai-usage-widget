import com.dillon.aiusage.util.FormatUtil;

public final class FormatUtilTest {
    private static void assertEq(String expected, String actual, String label) {
        if (!expected.equals(actual)) {
            throw new AssertionError(label + ": expected <" + expected + "> got <" + actual + ">");
        }
    }

    private static void assertIntEq(int expected, int actual, String label) {
        if (expected != actual) {
            throw new AssertionError(label + ": expected <" + expected + "> got <" + actual + ">");
        }
    }

    public static void main(String[] args) {
        long base = FormatUtil.parseIsoMillis("2026-12-30T01:00:00.000Z");
        if (base <= 0) throw new AssertionError("parseIsoMillis failed");
        assertIntEq(0, (int) FormatUtil.parseIsoMillis("null"), "null iso");

        assertEq("3h 59m", FormatUtil.formatCountdown(FormatUtil.parseIsoMillis("2026-12-30T04:59:33.000Z"), base), "countdown hrs");
        assertEq("2d 12h", FormatUtil.formatCountdown(base + (60L * 3600_000L), base), "countdown days");
        assertEq("Reset", FormatUtil.formatCountdown(base - 1000L, base), "countdown expired");
        assertEq("", FormatUtil.formatCountdown(0L, base), "countdown empty");

        assertEq("now", FormatUtil.formatAge(base - 10_000L, base), "age now");
        assertEq("15m ago", FormatUtil.formatAge(base - 15 * 60_000L, base), "age mins");
        assertEq("3h ago", FormatUtil.formatAge(base - 3 * 3600_000L, base), "age hrs");

        assertEq("$4.25", FormatUtil.formatUsd(4.25), "usd small");
        assertEq("$21.90", FormatUtil.formatUsd(21.90), "usd tens");
        assertEq("$877", FormatUtil.formatUsd(877.38), "usd hundreds");
        assertEq("$5.18k", FormatUtil.formatUsd(5183.09), "usd thousands");

        assertEq("1.50B", FormatUtil.formatTokens(1_504_245_107L), "tokens B");
        assertEq("34.4M", FormatUtil.formatTokens(34_433_438L), "tokens M");
        assertEq("523K", FormatUtil.formatTokens(523_100L), "tokens K");

        assertIntEq(0xFF10B981, FormatUtil.parseColorSafe("#10B981", 0), "valid color");
        assertIntEq(0xFF123456, FormatUtil.parseColorSafe("bad", 0xFF123456), "fallback color");
        System.out.println("FormatUtilTest: all assertions passed!");
    }
}
