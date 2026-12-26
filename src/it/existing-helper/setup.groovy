def git = { String... args ->
    def process = (['git', '-c', 'user.name=test', '-c', 'user.email=test@example.com', '-c', 'commit.gpgsign=false',
                    '-c', 'core.hooksPath=/dev/null'] + (args as List)).execute(null, basedir)
    def output = new StringBuilder()
    process.waitForProcessOutput(output, output)
    assert process.exitValue() == 0 : output
}

def write = { String path, String text ->
    def f = new File(basedir, path)
    f.parentFile.mkdirs()
    f.text = text
}

write('src/main/java/demo/Old.java', '''package demo;

class Old {
    static boolean isEmpty(String text) {
        return text == null || text.isEmpty();
    }
}
''')
git('init', '-q', '-b', 'main')
git('add', '-A')
git('commit', '-q', '-m', 'feat: start')
git('switch', '-q', '-c', 'feature')

write('src/main/java/demo/Texts.java', '''package demo;

class Texts {
    static boolean isBlank(String text) {
        return text == null || text.trim().isEmpty();
    }

    static String greeting(String name) {
        return "Hello " + name;
    }
}
''')
return true
