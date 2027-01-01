import groovy.json.JsonSlurper

assert new File(basedir, 'build.log').text.contains('BUILD SUCCESS')

def findings = { String module ->
    new JsonSlurper().parse(new File(basedir, "$module/target/hygiene-report.json")).findings
            .findAll { it.ruleId == 'HM-DEP-006' }.collect { [it.severity, it.message, it.location.file, it.location.startLine] }
}

// without-source never had any, so its new class is no news
assert findings('.') == [
        ['INFO', 'com.example.hidden:new-one 2.0.0 is new in this project and has 1 class without source: text/Updater.class',
         'app/pom.xml', 34],
        ['WARNING', 'com.example.hidden:text-tools 1.4.2 (through com.example.hidden:report-starter) has 1 class without'
                + ' source that 1.4.1 didn\'t have: text/Updater.class', 'bom/pom.xml', 19],
]
// it runs once for all modules
assert findings('bom').isEmpty() && findings('app').isEmpty()
assert !new File(basedir, 'target/hygiene-old-poms').exists()

return true
