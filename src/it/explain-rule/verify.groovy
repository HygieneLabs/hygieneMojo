def log = new File(basedir, 'build.log').text
assert log.contains('HM-SEC-002: Random looking value')
assert log.contains('## Why it matters')
assert log.contains('## How to fix it')
return true
