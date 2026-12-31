package online.arlindhyseni.dataforge.recipe;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Collection;
import java.util.HexFormat;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Finds columns about real people, by their values where that is possible and else by their names, and hides them. */
public final class Personal {
    private Personal() {}

    public enum Kind { EMAIL, PHONE, IBAN, CARD, IP, NAME, ADDRESS, BIRTHDAY, NATIONAL_ID }

    private static final Pattern EMAIL = Pattern.compile("[^@\\s]{1,64}@[^@\\s]+\\.[^@\\s.]{2,}");
    private static final Pattern PHONE = Pattern.compile("(\\+|00)[1-9][\\d /().-]{7,18}|0\\d{1,3}[ /.-]\\d[\\d /.-]{4,12}");
    private static final Pattern IP = Pattern.compile("((25[0-5]|2[0-4]\\d|1?\\d?\\d)(\\.|$)){4}");

    /** At least 8 of 10 values have to look like it. */
    static Kind find(String name, Collection<String> values, Recipe.Type type) {
        if (values.isEmpty()) return null;
        if (type == Recipe.Type.TEXT || type == Recipe.Type.NUMBER) {
            if (most(values, text -> EMAIL.matcher(text).matches())) return Kind.EMAIL;
            if (most(values, Personal::isIban)) return Kind.IBAN;
            if (most(values, Personal::isCard)) return Kind.CARD;
            if (most(values, text -> IP.matcher(text).matches())) return Kind.IP;
            if (most(values, text -> PHONE.matcher(text).matches())) return Kind.PHONE;
        }
        var words = " " + name.replaceAll("([a-z])([A-Z])", "$1 $2").toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}]+", " ").strip() + " ";
        if (type == Recipe.Type.DATE && words.matches(".* (birth|birthday|born|birthdate|dob|datelindja|ditelindja) .*")) return Kind.BIRTHDAY;
        if (type == Recipe.Type.TEXT) {
            if (words.matches(".* (customer|client|person|patient|employee|student|contact|owner|full name|first name|last name|surname|firstname|lastname|emri|mbiemri|klienti) .*") && !words.matches(".* (id|no|nr|type|count|status|group|email) .*")) return Kind.NAME;
            if (words.matches(".* (address|street|adresa|rruga) .*") && !words.contains("email")) return Kind.ADDRESS;
            if (words.equals(" name ") && most(values, text -> text.strip().matches("\\p{Lu}\\p{L}+( \\p{Lu}[\\p{L}.-]*){1,3}"))) return Kind.NAME;
        }
        if (type != Recipe.Type.DATE && words.matches(".* (personal (id|no|nr|number)|national id|passport|ssn|numri personal|social security) .*")) return Kind.NATIONAL_ID;
        return null;
    }

    private static boolean most(Collection<String> values, Predicate<String> fits) { return values.stream().filter(value -> fits.test(value.strip())).count() * 10 >= values.size() * 8L; }

    /** The check digits of the bank: the number has to give 1 when it is divided by 97. */
    static boolean isIban(String text) {
        var plain = text.replace(" ", "").toUpperCase(Locale.ROOT);
        if (!plain.matches("[A-Z]{2}\\d{2}[A-Z0-9]{11,30}")) return false;
        var digits = new StringBuilder();
        for (var letter : (plain.substring(4) + plain.substring(0, 4)).toCharArray()) digits.append(Character.getNumericValue(letter));
        return new BigInteger(digits.toString()).mod(BigInteger.valueOf(97)).intValue() == 1;
    }

    /** The check digit of a card, after Luhn. */
    static boolean isCard(String text) {
        var plain = text.replaceAll("[ -]", "");
        if (!plain.matches("[2-6]\\d{12,18}")) return false;
        var sum = 0;
        for (var index = 0; index < plain.length(); index++) {
            var digit = plain.charAt(plain.length() - 1 - index) - '0';
            if (index % 2 == 1) { digit *= 2; if (digit > 9) digit -= 9; }
            sum += digit;
        }
        return sum % 10 == 0;
    }

    /** CODE gives the same code for the same value, so rows can still be counted and joined, but nobody can read them. */
    static String mask(String text, String how, byte[] salt) {
        var value = text.strip();
        return switch (how) {
            case "LAST" -> value.length() <= 4 ? "••••" : "•••• " + value.substring(value.length() - 4);
            case "INITIALS" -> {
                var result = new StringBuilder();
                for (var word : value.split("\\s+")) result.append(result.isEmpty() ? "" : " ").appendCodePoint(Character.toUpperCase(word.codePointAt(0))).append('.');
                yield result.toString();
            }
            case "CODE" -> code(value.toLowerCase(Locale.ROOT), salt);
            default -> "••••";
        };
    }

    private static String code(String value, byte[] salt) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(salt.length == 0 ? new byte[1] : salt, "HmacSHA256"));
            return "#" + HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)), 0, 6);
        } catch (GeneralSecurityException impossible) { throw new IllegalStateException(impossible); }
    }
}
