package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.Severity;
import io.github.hygienelabs.hygiene.model.ValidationContext;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

// credit card numbers and IBANs in any text file, test resources included. test data is sometimes copied from
// production, and HM-SEC-001 leaves src/test alone on purpose. a number is only reported when its checksum is
// right, but a generated number has one too, so this can only warn
public final class PaymentDataValidator implements HygieneValidator {

    static final String RULE_ID = "HM-SEC-005";

    // a bigger file is a data dump or a build result, HM-BLD-002 reports it
    private static final long MAX_BYTES = 5L * 1024 * 1024;
    // a zero byte in the start means that it is not text
    private static final int PROBE_BYTES = 8192;

    private static final String NOT_PART_OF_A_WORD = "(?<![\\p{L}\\p{N}_.])";
    private static final String NOT_CONTINUED = "(?![\\p{L}\\p{N}_]|\\.\\d)";

    // 13 to 19 digits that nothing touches. a longer id or a number with letters around it is no card
    private static final Pattern CARD_PLAIN = Pattern.compile(NOT_PART_OF_A_WORD + "\\d{13,19}" + NOT_CONTINUED);
    // 4-4-4-1..7, 4-6-5 and 4-6-4 with one kind of separator. more groups after it make it another number,
    // an expiry date or a code after it do not
    private static final Pattern CARD_GROUPED = Pattern.compile(NOT_PART_OF_A_WORD + "(?<!\\d[ -])\\d{4}([ -])"
            + "(?:\\d{4}\\1\\d{4}\\1\\d{1,7}|\\d{6}\\1\\d{4,5})(?![\\p{L}\\p{N}_]|\\.\\d|\\1\\d{4})");

    private static final Pattern IBAN_PLAIN = Pattern.compile(
            "(?<![\\p{L}\\p{N}_])[A-Z]{2}\\d{2}[A-Z0-9]{11,30}(?![\\p{L}\\p{N}_])", Pattern.CASE_INSENSITIVE);
    // the paper form: groups of four, and what is left at the end
    private static final Pattern IBAN_GROUPED = Pattern.compile("(?<![\\p{L}\\p{N}_])[A-Z]{2}\\d{2}"
            + "(?: [A-Z0-9]{4}){2,7}(?: [A-Z0-9]{1,3})?(?![\\p{L}\\p{N}_])", Pattern.CASE_INSENSITIVE);

    // the numbers that payment providers and banks publish for tests and documentation
    private static final Set<String> TEST_CARDS = Set.of(
            // Stripe
            "4242424242424242", "4000056655665556", "5555555555554444", "2223003122003222", "5200828282828210",
            "5105105105105100", "378282246310005", "371449635398431", "6011111111111117", "6011000990139424",
            "3056930009020004", "36227206271667", "3566002020360505", "6200000000000005", "4000000000000002",
            "4000000000009995", "4000000000000069", "4000000000000127", "4000002500003155", "4000002760003184",
            // PayPal, Braintree, Authorize.Net and others
            "4111111111111111", "4012888888881881", "4222222222222", "5431111111111111", "378734493671000",
            "30569309025904", "38520000023237", "6011601160116611", "3530111333300000", "4005519200000004",
            "4009348888881881", "4012000033330026", "4012000077777777", "4217651111111119", "4500600000000061",
            "4000111111111115", "370000000000002", "6011000000000012", "5424000000000015", "4007000000027");

    // examples of the standard and of banks, without spaces and in capitals
    private static final Set<String> TEST_IBANS = Set.of(
            "DE89370400440532013000", "GB82WEST12345698765432", "FR1420041010050500013M02606",
            "NL91ABNA0417164300", "ES9121000418450200051332", "IT60X0542811101000000123456",
            "CH9300762011623852957", "BE68539007547034", "AT611904300234573201", "GB29NWBK60161331926819",
            "DE02120300000000202051", "DE75512108001245126199", "NO9386011117947", "SE4550000000058398257466",
            "DK5000400440116243", "FI2112345600000785", "PL61109010140000071219812874",
            "PT50000201231234567890154", "IE29AIBK93115212345678", "LU280019400644750000");

    // length of an IBAN by country, ISO 13616
    private static final Map<String, Integer> IBAN_LENGTHS = lengths(
            "AD24 AE23 AL28 AT20 AZ28 BA20 BE16 BG22 BH22 BI27 BR29 BY28 CH21 CR22 CY28 CZ24 DE22 DJ27 DK18 DO28 "
                    + "EE20 EG29 ES24 FI18 FK18 FO18 FR27 GB22 GE22 GI23 GL18 GR27 GT28 HR21 HU28 IE22 IL23 IQ23 "
                    + "IS26 IT27 JO30 KW30 KZ20 LB28 LC32 LI21 LT20 LU20 LV21 LY25 MC27 MD24 ME22 MK19 MN20 MR27 "
                    + "MT31 MU30 NI28 NL18 NO15 OM23 PK24 PL28 PS29 PT25 QA29 RO24 RS22 RU33 SA24 SC31 SD18 SE24 "
                    + "SI19 SK24 SM27 SO23 ST25 SV28 TL23 TN24 TR26 UA29 VA22 VG24 XK20 YE30");

    private static Map<String, Integer> lengths(String codes) {
        return Arrays.stream(codes.split(" "))
                .collect(Collectors.toUnmodifiableMap(c -> c.substring(0, 2), c -> Integer.parseInt(c.substring(2))));
    }

    @Override
    public ValidationScope scope() {
        return ValidationScope.ROOT_ONLY;
    }

    @Override
    public List<Finding> validate(ValidationContext context) {
        if (!context.getConfiguration().isCheckPaymentData()) return List.of();

        List<Finding> findings = new ArrayList<>();
        for (String path : RepositoryFiles.list(context)) {
            File file = new File(context.getProjectRoot(), path);
            if (file.length() <= MAX_BYTES && isText(file)) scanFile(context, path, findings);
        }
        return List.copyOf(findings);
    }

    private static boolean isText(File file) {
        try (InputStream in = Files.newInputStream(file.toPath())) {
            for (byte b : in.readNBytes(PROBE_BYTES)) {
                if (b == 0) return false;
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private void scanFile(ValidationContext context, String path, List<Finding> findings) {
        List<String> lines = RepositoryFiles.readLines(context, path);
        for (int i = 0; i < lines.size(); i++) {
            for (String shown : found(lines.get(i))) {
                findings.add(Finding.of(Severity.WARNING, getClass().getSimpleName(),
                        "Possible " + shown + " at " + path + ":" + (i + 1)
                                + ". Payment data copied from production is readable by everyone who can read the"
                                + " repository. Use a number from the test data of your payment provider.",
                        RULE_ID, FindingLocation.at(path, i + 1)));
            }
        }
    }

    // what is on the line, without the numbers themselves
    static List<String> found(String line) {
        List<String> shown = new ArrayList<>();
        for (Pattern pattern : List.of(CARD_PLAIN, CARD_GROUPED)) {
            Matcher matcher = pattern.matcher(line);
            while (matcher.find()) {
                String digits = matcher.group().replaceAll("\\D", "");
                if (isCardNumber(digits)) shown.add("credit card number ending in " + last4(digits));
            }
        }
        for (Pattern pattern : List.of(IBAN_PLAIN, IBAN_GROUPED)) {
            Matcher matcher = pattern.matcher(line);
            while (matcher.find()) {
                String iban = ibanIn(matcher.group());
                if (iban != null) shown.add("IBAN " + iban.substring(0, 2) + "… ending in " + last4(iban));
            }
        }
        return shown;
    }

    private static String last4(String number) {
        return number.substring(number.length() - 4);
    }

    // digits only
    static boolean isCardNumber(String digits) {
        return digits.length() >= 13 && digits.length() <= 19 && hasKnownIssuer(digits) && luhn(digits)
                && !TEST_CARDS.contains(digits) && !digits.contains("0000") && digits.chars().distinct().count() > 2;
    }

    // Visa, Mastercard, American Express, Discover, Diners Club, JCB and UnionPay: the prefix and the length
    private static boolean hasKnownIssuer(String digits) {
        int length = digits.length();
        int two = Integer.parseInt(digits.substring(0, 2));
        int three = Integer.parseInt(digits.substring(0, 3));
        int four = Integer.parseInt(digits.substring(0, 4));
        if (digits.charAt(0) == '4') return length == 13 || length == 16 || length == 19;
        if ((two >= 51 && two <= 55) || (four >= 2221 && four <= 2720)) return length == 16;
        if (two == 34 || two == 37) return length == 15;
        if (two == 62 || four == 6011 || two == 65 || (three >= 644 && three <= 649)
                || (four >= 3528 && four <= 3589)) {
            return length >= 16;
        }
        return (three >= 300 && three <= 305 || four == 3095 || two == 36 || two == 38 || two == 39) && length == 14;
    }

    private static boolean luhn(String digits) {
        int sum = 0;
        boolean second = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int digit = digits.charAt(i) - '0';
            if (second) {
                digit *= 2;
                if (digit > 9) digit -= 9;
            }
            sum += digit;
            second = !second;
        }
        return sum % 10 == 0;
    }

    // the IBAN in a match, in capitals and without spaces. null when there is none. in the paper form the last
    // group can be a word after the number, so shorter forms are tried too
    private static String ibanIn(String match) {
        String[] groups = match.split(" ");
        for (int count = groups.length; count >= 1; count--) {
            String iban = String.join("", Arrays.copyOf(groups, count)).toUpperCase(Locale.ROOT);
            if (isIban(iban)) return TEST_IBANS.contains(iban) ? null : iban;
        }
        return null;
    }

    static boolean isIban(String iban) {
        Integer length = IBAN_LENGTHS.get(iban.substring(0, 2));
        return length != null && iban.length() == length && mod97(iban) == 1;
    }

    // the first four characters go to the end, letters become 10 to 35, and the number is divided by 97
    private static int mod97(String iban) {
        String rearranged = iban.substring(4) + iban.substring(0, 4);
        int remainder = 0;
        for (int i = 0; i < rearranged.length(); i++) {
            int value = Character.digit(rearranged.charAt(i), 36);
            remainder = (value > 9 ? remainder * 100 + value : remainder * 10 + value) % 97;
        }
        return remainder;
    }
}
