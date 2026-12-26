import groovy.json.JsonSlurper

assert new File(basedir, 'build.log').text.contains('BUILD SUCCESS')

def report = new JsonSlurper().parse(new File(basedir, 'target/hygiene-report.json'))
def mismatches = report.findings.findAll { it.ruleId == 'HM-GOV-007' }

// the jar has two libraries, the sbom lists only the parser. the project itself isn't a library in it
assert mismatches.size() == 1 : mismatches
assert mismatches[0].message == "sbom-mismatch-1.0.0.jar contains com.example:cache 2.1.0, but target/classes/META-INF/sbom/bom.json doesn't list it"

return true
