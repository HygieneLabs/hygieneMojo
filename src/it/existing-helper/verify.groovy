import groovy.json.JsonSlurper

assert new File(basedir, 'build.log').text.contains('BUILD SUCCESS')

def report = new JsonSlurper().parse(new File(basedir, 'target/hygiene-report.json'))
def hints = report.findings.findAll { it.ruleId == 'HM-SRC-006' }

// isEmpty is also in commons-lang3, but it was there before this branch
assert hints.size() == 1 : hints
assert hints[0].message.startsWith('isBlank(String) at src/main/java/demo/Texts.java:4 is also in commons-lang3 3.20.0: StringUtils.isBlank(CharSequence)')

return true
