# HM-SEC-005: Payment data

**Severity:** WARNING · **Default:** off, turn it on with `-Dhygiene.checkPaymentData=true` · **Validator:** `PaymentDataValidator`

A credit card number or an IBAN in a text file of the repository. Test resources are checked too, unlike in [HM-SEC-001](HM-SEC-001.md), which leaves `src/test` alone.

A number is reported when its checksum is right: the Luhn check for a card number, which also has to start like a Visa, Mastercard, American Express, Discover, Diners Club, JCB or UnionPay card and have the length of that card, and the check digits for an IBAN, which also has to have the length of its country. Card numbers may be written together or in groups, with a space or a hyphen. IBANs may be written together or in groups of four. The message shows the last four characters of the number at most, never the number. Files that git ignores, binary files and files above 5 MB are not read.

## Why it matters

Test data is sometimes copied from production. Then real payment data is readable by everyone who can read the repository, and it stays in the history after the file is changed.

## Reported

`src/test/resources/customers.csv`:

```csv
name,card
Anna,4539148803436467
```

A card number in groups, in the form that people write.

`src/test/resources/order.json`:

```json
{"payer": "Anna", "card": "4539 1488 0343 6467", "expires": "12/29"}
```

### An IBAN

`src/test/resources/payout.properties`:

```properties
payout.account=DE16370269000123456789
```

### An IBAN in groups

`docs/invoice.txt`:

```text
Please pay to DE16 3702 6900 0123 4567 89 within 14 days.
```

## Not reported

The numbers that payment providers and banks publish for tests, such as `4242 4242 4242 4242`, and the examples of the IBAN standard.

`src/test/resources/customers.csv`:

```csv
name,card,account
Anna,4242 4242 4242 4242,DE89 3704 0044 0532 0130 00
```

### A long numeric id

A number of 20 digits is no card, even when its checksum is right.

`src/test/resources/events.json`:

```json
{"eventId": "45391488034364671230", "createdAt": 1767225600000}
```

### Numbers in other words

A number that has letters around it, or a number with a wrong checksum.

`src/test/resources/ids.txt`:

```text
order-4539148803436468
trace4539148803436467
```

## How to fix it

Replace the number with one from the test data of your payment provider, or with a made-up one that does not pass the checksum. If the number is real, remove it from the history too, it is still in the old commits.

## Good to know

A number that was generated can have a valid checksum as well, and so can a long id that starts like a card number. The rule can't tell them from real data, so it only warns. It ignores numbers that have only one or two different digits, such as `4000 0000 0000 0000`. It also ignores card numbers with four zeros in a row, as most test cards of payment providers have them. Test IBANs of a provider can be reported, and a waiver for the file helps. It does not look for names or email addresses.

## Accept a finding or turn the rule off

To accept one finding until a date, add a [waiver](../existing-projects.md#waivers) with `"ruleId": "HM-SEC-005"`. To turn the rule off, use `-Dhygiene.disabledRules=HM-SEC-005` or `<disabledRules>` in the [pom](../configuration.md).
