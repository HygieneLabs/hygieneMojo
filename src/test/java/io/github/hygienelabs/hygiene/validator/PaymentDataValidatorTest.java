package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.FindingLocation;
import io.github.hygienelabs.hygiene.model.HygieneConfiguration;
import io.github.hygienelabs.hygiene.model.Severity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static io.github.hygienelabs.hygiene.TestProjects.context;
import static io.github.hygienelabs.hygiene.TestProjects.link;
import static io.github.hygienelabs.hygiene.TestProjects.write;
import static org.assertj.core.api.Assertions.assertThat;

// the numbers are made in the tests and not written down, so that no real looking number is in the repository
class PaymentDataValidatorTest {

    private static final String VISA = withCheckDigit("453914880343646");
    private static final String MASTERCARD = withCheckDigit("535512345678901");
    private static final String AMEX = withCheckDigit("37123456789012");
    private static final String DINERS = withCheckDigit("3056123456789");
    private static final String DISCOVER = withCheckDigit("601112345678901");
    private static final String JCB = withCheckDigit("353012345678901");
    private static final String UNIONPAY = withCheckDigit("622012345678901");
    private static final String IBAN = iban("DE", "370269000123456789");

    @TempDir
    Path root;

    @TempDir
    Path outside;

    private final PaymentDataValidator validator = new PaymentDataValidator();

    private static HygieneConfiguration enabled() {
        HygieneConfiguration cfg = new HygieneConfiguration();
        cfg.setCheckPaymentData(true);
        return cfg;
    }

    private List<Finding> run() {
        return validator.validate(context(root, enabled()));
    }

    private static String withCheckDigit(String body) {
        for (int digit = 0; digit <= 9; digit++) {
            if (luhnIsRight(body + digit)) return body + digit;
        }
        throw new IllegalStateException(body);
    }

    private static boolean luhnIsRight(String number) {
        int sum = 0;
        for (int i = 0; i < number.length(); i++) {
            int digit = number.charAt(number.length() - 1 - i) - '0';
            if (i % 2 == 1) digit = digit * 2 > 9 ? digit * 2 - 9 : digit * 2;
            sum += digit;
        }
        return sum % 10 == 0;
    }

    private static String iban(String country, String bban) {
        String rearranged = bban + country + "00";
        int remainder = 0;
        for (char c : rearranged.toCharArray()) {
            int value = Character.digit(c, 36);
            remainder = (value > 9 ? remainder * 100 + value : remainder * 10 + value) % 97;
        }
        return country + String.format("%02d", 98 - remainder) + bban;
    }

    private static String grouped(String digits, String separator, int... sizes) {
        StringBuilder text = new StringBuilder();
        int from = 0;
        for (int size : sizes) {
            if (from > 0) text.append(separator);
            text.append(digits, from, from + size);
            from += size;
        }
        return text.append(from < digits.length() ? separator + digits.substring(from) : "").toString();
    }

    private static String alter(String number) {
        char last = number.charAt(number.length() - 1);
        return number.substring(0, number.length() - 1) + (last == '0' ? '1' : (char) (last - 1));
    }

    @Test
    void offByDefault() throws Exception {
        write(root, "src/test/resources/a.csv", VISA + "\n");

        assertThat(validator.validate(context(root))).isEmpty();
        assertThat(run()).hasSize(1);
    }

    @Test
    void cardNumberIsAWarningWithAFileAndALine() throws Exception {
        write(root, "src/test/resources/customers.csv", "name,card\nAnna," + VISA + "\n");

        assertThat(run()).singleElement().satisfies(f -> {
            assertThat(f.severity()).isEqualTo(Severity.WARNING);
            assertThat(f.ruleId()).isEqualTo("HM-SEC-005");
            assertThat(f.location()).isEqualTo(FindingLocation.at("src/test/resources/customers.csv", 2));
            assertThat(f.message()).contains("credit card number ending in " + VISA.substring(12),
                    "src/test/resources/customers.csv:2");
        });
    }

    @Test
    void theMessageNeverHasTheNumber() throws Exception {
        write(root, "a.txt", VISA + "\n" + grouped(MASTERCARD, " ", 4, 4, 4) + "\n" + IBAN + "\n"
                + grouped(IBAN, " ", 4, 4, 4, 4, 4) + "\n");

        List<Finding> findings = run();

        assertThat(findings).hasSize(4);
        for (Finding finding : findings) {
            String message = finding.message();
            for (String number : List.of(VISA, MASTERCARD, IBAN)) {
                assertThat(message).doesNotContain(number, number.substring(0, 6), number.substring(2, 12));
            }
            assertThat(message).doesNotContainPattern("\\d{5}");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"src/test/java/ATest.java", "src/test/resources/data.json", "module/src/test/data.sql",
            "tests/fixtures/users.csv", "__tests__/user.test.js", "test_user.py", "src/main/resources/seed.sql",
            "docs/notes.md", "README.md", "data.txt", "Dockerfile", "x.unknown-extension"})
    void allTextFilesAreReadTestResourcesToo(String path) throws Exception {
        write(root, path, "card = \"" + VISA + "\"\n");

        assertThat(run()).singleElement()
                .satisfies(f -> assertThat(f.location()).isEqualTo(FindingLocation.at(path, 1)));
    }

    @Test
    void everyKindOfCardIsFound() throws Exception {
        for (String number : List.of(VISA, MASTERCARD, AMEX, DINERS, DISCOVER, JCB, UNIONPAY,
                withCheckDigit("222112345678901"), withCheckDigit("411234567890"), withCheckDigit("411234567890123456"),
                withCheckDigit("650012345678901"), withCheckDigit("645123456789012"), withCheckDigit("3005123456789"),
                withCheckDigit("3095123456789"), withCheckDigit("3612345678901"), withCheckDigit("3812345678901"))) {
            write(root, "n.txt", number + "\n");

            assertThat(run()).as(number).hasSize(1);
        }
    }

    @Test
    void numbersInGroupsAreFound() throws Exception {
        write(root, "spaces.txt", grouped(VISA, " ", 4, 4, 4) + "\n");
        write(root, "hyphens.txt", grouped(MASTERCARD, "-", 4, 4, 4) + "\n");
        write(root, "amex.txt", grouped(AMEX, " ", 4, 6) + "\n");
        write(root, "diners.txt", grouped(DINERS, " ", 4, 6) + "\n");
        write(root, "long.txt", grouped(withCheckDigit("411234567890123456"), " ", 4, 4, 4) + "\n");

        assertThat(run()).hasSize(5);
    }

    @Test
    void whatIsAroundTheNumberDoesNotHideIt() throws Exception {
        write(root, "a.txt", String.join("\n",
                "card: " + VISA + " 12/29",
                "\"" + VISA + "\",\"123\"",
                VISA + ",Anna",
                grouped(VISA, " ", 4, 4, 4) + " 12/29",
                grouped(VISA, " ", 4, 4, 4) + " 123",
                "(" + VISA + ")",
                "card=" + VISA + ".") + "\n");

        assertThat(run()).extracting(f -> f.location().startLine()).containsExactly(1, 2, 3, 4, 5, 6, 7);
    }

    @Test
    void twoNumbersOnALineAreTwoFindings() throws Exception {
        write(root, "a.txt", VISA + " " + MASTERCARD + " " + IBAN + "\n");

        assertThat(run()).hasSize(3);
    }

    @ParameterizedTest
    @ValueSource(strings = {"4242424242424242", "4242 4242 4242 4242", "4242-4242-4242-4242", "4111111111111111",
            "5555555555554444", "378282246310005", "3782 822463 10005", "6011111111111117", "4012888888881881",
            "4000056655665556", "4222222222222", "2223003122003222", "3530111333300000", "30569309025904",
            "4000000000009987", "4000002760000016", "4000000000000341"})
    void wellKnownTestNumbersAreIgnored(String number) throws Exception {
        write(root, "src/test/resources/a.csv", "card," + number + "\n");

        assertThat(run()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"4444444444444448", "5555555555555557"})
    void numbersMadeOfTwoDigitsAreIgnored(String number) throws Exception {
        write(root, "a.csv", number + "\n");

        assertThat(run()).isEmpty();
    }

    @Test
    void longNumericIdsAreNotReported() throws Exception {
        String longer = withCheckDigit("4539148803436467123");
        String snowflake = withCheckDigit("123456789012345678");
        write(root, "src/test/resources/ids.json", String.join("\n",
                "{\"id\": \"" + longer + "\"}",
                "{\"id\": \"" + withCheckDigit("5355123456789012345") + "0\"}",
                "{\"tweet\": " + snowflake + "}",
                "{\"createdAt\": 1767225600000}",
                "{\"createdAt\": \"" + withCheckDigit("171234567890") + "\"}",
                "{\"uuid\": \"123e4567-e89b-12d3-a456-426614174000\"}",
                "{\"sha\": \"4539148803436467a8f3c2d1e0b9\"}",
                "{\"sha\": \"a8f3c2d14539148803436467\"}",
                "{\"sha\": \"x" + VISA + "\"}",
                "{\"sha\": \"" + VISA + "x\"}",
                "{\"sha\": \"" + VISA + "_1\"}",
                "{\"price\": " + VISA + ".25}",
                "{\"version\": 1." + VISA + "}",
                "{\"sequence\": \"" + grouped(VISA + "12345678", " ", 4, 4, 4, 4, 4) + "\"}",
                "{\"sequence\": \"12 " + grouped(VISA, " ", 4, 4, 4) + "\"}",
                "{\"sequence\": \"" + grouped(VISA, " ", 4, 4, 4) + " " + grouped(MASTERCARD, " ", 4, 4, 4) + "\"}") + "\n");

        assertThat(run()).isEmpty();
    }

    @Test
    void aWrongChecksumIsNotReported() throws Exception {
        write(root, "a.txt", alter(VISA) + "\n" + alter(IBAN) + "\n" + grouped(alter(VISA), " ", 4, 4, 4) + "\n");

        assertThat(run()).isEmpty();
    }

    @Test
    void aNumberThatNoIssuerHasIsNotReported() throws Exception {
        write(root, "a.txt", String.join("\n",
                withCheckDigit("123412341234123"),
                withCheckDigit("41123456789012"),
                withCheckDigit("51123456789012"),
                withCheckDigit("341234567890"),
                withCheckDigit("30612345678901"),
                withCheckDigit("361234567890"),
                withCheckDigit("7712345678901234"),
                withCheckDigit("500012345678901"),
                withCheckDigit("60112345678")) + "\n");

        assertThat(run()).isEmpty();
    }

    @Test
    void ibanIsFoundAlone() throws Exception {
        write(root, "src/test/resources/payout.properties", "payout.account=" + IBAN + "\n");

        assertThat(run()).singleElement().satisfies(f -> {
            assertThat(f.location()).isEqualTo(FindingLocation.at("src/test/resources/payout.properties", 1));
            assertThat(f.message()).contains("IBAN DE… ending in " + IBAN.substring(18));
        });
    }

    @Test
    void ibanInGroupsIsFound() throws Exception {
        write(root, "a.txt", String.join("\n",
                "pay to " + grouped(IBAN, " ", 4, 4, 4, 4, 4) + " today",
                grouped(IBAN, " ", 4, 4, 4, 4, 4) + " OK",
                grouped(iban("AT", "1904300234573202"), " ", 4, 4, 4, 4, 4) + " OK",
                grouped(iban("NO", "86011117948"), " ", 4, 4, 4) + ".",
                IBAN.toLowerCase(),
                "IBAN:" + IBAN) + "\n");

        assertThat(run()).extracting(f -> f.location().startLine()).containsExactly(1, 2, 3, 4, 5, 6);
    }

    @Test
    void examplesOfTheStandardAreIgnored() throws Exception {
        write(root, "a.txt", String.join("\n", "DE89370400440532013000", "DE89 3704 0044 0532 0130 00",
                "GB82 WEST 1234 5698 7654 32", "fr1420041010050500013m02606", "NL91ABNA0417164300") + "\n");

        assertThat(run()).isEmpty();
    }

    @Test
    void notAnIbanWhenTheLengthTheCountryOrTheChecksumIsWrong() throws Exception {
        write(root, "a.txt", String.join("\n",
                IBAN + "1",
                IBAN.substring(0, IBAN.length() - 1),
                iban("ZZ", "370269000123456789"),
                "X" + IBAN,
                IBAN + "X",
                "AB12 CD34",
                "DE89 3704 0044 0532 0130",
                "DE00 0000 0000 0000 0000 00") + "\n");

        assertThat(run()).isEmpty();
    }

    @Test
    void binaryFilesAreSkipped() throws Exception {
        Files.write(root.resolve("image.bin"), ("\0\0" + VISA + "\n").getBytes(StandardCharsets.UTF_8));

        assertThat(run()).isEmpty();
    }

    @Test
    void bigFilesAreSkipped() throws Exception {
        write(root, "dump.sql", VISA + "\n" + " ".repeat(5 * 1024 * 1024));
        write(root, "small.sql", VISA + "\n");

        assertThat(run()).singleElement()
                .satisfies(f -> assertThat(f.location().filePath()).isEqualTo("small.sql"));
    }

    @Test
    void whatGitIgnoresIsSkipped() throws Exception {
        write(root, ".gitignore", "local-data/\nsecret.txt\n");
        write(root, "local-data/cards.csv", VISA + "\n");
        write(root, "secret.txt", VISA + "\n");
        write(root, "public.txt", VISA + "\n");

        assertThat(run()).singleElement()
                .satisfies(f -> assertThat(f.location().filePath()).isEqualTo("public.txt"));
    }

    @Test
    void buildOutputAndDependenciesAreSkipped() throws Exception {
        write(root, "target/classes/cards.csv", VISA + "\n");
        write(root, "node_modules/lib/cards.json", VISA + "\n");

        assertThat(run()).isEmpty();
    }

    @Test
    void aLinkIsNotFollowed() throws Exception {
        Path target = write(outside, "cards.csv", VISA + "\n");
        link(root.resolve("cards-link.csv"), target);

        assertThat(run()).isEmpty();
    }

    @Test
    void theScopeIsTheRoot() {
        assertThat(validator.scope()).isEqualTo(ValidationScope.ROOT_ONLY);
    }

    @ParameterizedTest
    @CsvSource({"AD, 24", "BE, 16", "GB, 22", "NO, 15", "RU, 33", "XK, 20"})
    void ibanLengthsAreChecked(String country, int length) {
        String bban = "1".repeat(length - 4);
        String right = iban(country, bban);

        assertThat(PaymentDataValidator.isIban(right)).isTrue();
        assertThat(PaymentDataValidator.isIban(right + "1")).isFalse();
    }
}
