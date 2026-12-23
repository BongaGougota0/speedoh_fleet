package automation.testing.speedoh.selectors;
import com.microsoft.playwright.Page;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

public final class SelectorAudit {

    private SelectorAudit() {}

    /** Prints OK (exactly 1 match), MISS (0), or MULTI (more than 1) for each constant in the group. */
    public static void report(Page page, Class<?> group) {
        System.out.println("--- Selector audit: " + group.getSimpleName() + " ---");
        for (Field f : group.getFields()) {
            if (f.getType() != String.class || !Modifier.isStatic(f.getModifiers())) continue;
            try {
                String selector = (String) f.get(null);
                int count = page.locator(selector).count();
                String status = count == 1 ? "OK   " : count == 0 ? "MISS " : "MULTI";
                System.out.printf("%s %-28s matches=%d%n", status, f.getName(), count);
            } catch (IllegalAccessException e) {
                throw new RuntimeException(e);
            }
        }
    }
}