package automation.testing.speedoh.util;

import org.quartz.CronExpression;

import java.text.ParseException;
import java.util.Arrays;
import java.util.Objects;
import java.util.stream.Collectors;

public final class CronExpressionNormalizer {

    private CronExpressionNormalizer() {
    }

    public static String normalize(String expression) throws ParseException {
        if (Objects.isNull(expression) || expression.isBlank()) {
            throw new ParseException("expression must not be blank", 0);
        }
        var fields = expression.trim().split("\\s+");
        var normalized = switch (fields.length) {
            case 5 -> normalizeUnix(fields);
            case 6, 7 -> normalizeQuartz(fields);
            default -> throw new ParseException(
                    "expected 5 fields (minute hour day month weekday) or "
                            + "6/7 fields (second minute hour day month weekday [year])",
                    0);
        };
        new CronExpression(normalized);
        return normalized;
    }

    private static String normalizeUnix(String[] fields) {
        var dayOfWeek = normalizeUnixDayOfWeek(fields[4]);
        var dayFields = normalizeDayOfMonthAndWeek(fields[2], dayOfWeek);
        return String.join(" ", "0", fields[0], fields[1], dayFields[0], fields[3], dayFields[1]);
    }

    private static String normalizeQuartz(String[] fields) {
        var dayFields = normalizeDayOfMonthAndWeek(fields[3], fields[5]);
        var normalized = fields.clone();
        normalized[3] = dayFields[0];
        normalized[5] = dayFields[1];
        return String.join(" ", normalized);
    }

    private static String[] normalizeDayOfMonthAndWeek(String dayOfMonth, String dayOfWeek) {
        if ("?".equals(dayOfMonth) || "?".equals(dayOfWeek)) {
            return new String[]{dayOfMonth, dayOfWeek};
        }
        if ("*".equals(dayOfMonth) && "*".equals(dayOfWeek)) {
            return new String[]{dayOfMonth, "?"};
        }
        if ("*".equals(dayOfMonth)) {
            return new String[]{"?", dayOfWeek};
        }
        if ("*".equals(dayOfWeek)) {
            return new String[]{dayOfMonth, "?"};
        }
        return new String[]{dayOfMonth, dayOfWeek};
    }

    private static String normalizeUnixDayOfWeek(String dayOfWeek) {
        return Arrays.stream(dayOfWeek.split(",", -1))
                .map(CronExpressionNormalizer::normalizeDayOfWeekPart)
                .collect(Collectors.joining(","));
    }

    private static String normalizeDayOfWeekPart(String part) {
        var slashIndex = part.indexOf('/');
        var base = slashIndex >= 0 ? part.substring(0, slashIndex) : part;
        var step = slashIndex >= 0 ? part.substring(slashIndex) : "";
        if ("*".equals(base) || "?".equals(base)) {
            return part;
        }
        var dashIndex = base.indexOf('-');
        if (dashIndex >= 0) {
            var start = base.substring(0, dashIndex);
            var end = base.substring(dashIndex + 1);
            return mapUnixDay(start) + "-" + mapUnixDay(end) + step;
        }
        return mapUnixDay(base) + step;
    }

    private static String mapUnixDay(String value) {
        if (!value.matches("\\d+")) {
            return value;
        }
        try {
            return switch (Integer.parseInt(value)) {
                case 0, 7 -> "SUN";
                case 1 -> "MON";
                case 2 -> "TUE";
                case 3 -> "WED";
                case 4 -> "THU";
                case 5 -> "FRI";
                case 6 -> "SAT";
                default -> value;
            };
        } catch (NumberFormatException ex) {
            return value;
        }
    }
}
