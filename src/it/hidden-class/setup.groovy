import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.tools.ToolProvider

def git = { String... args ->
    def process = (['git', '-c', 'user.name=test', '-c', 'user.email=test@example.com', '-c', 'commit.gpgsign=false',
                    '-c', 'core.hooksPath=/dev/null'] + (args as List)).execute(null, basedir)
    def output = new StringBuilder()
    process.waitForProcessOutput(output, output)
    assert process.exitValue() == 0 : output
}
def change = { String path, Closure<String> edit ->
    def file = new File(basedir, path)
    file.text = edit(file.text)
}
def zip = { File file, Map<String, byte[]> entries ->
    new ZipOutputStream(new FileOutputStream(file)).withCloseable { out ->
        entries.each { name, bytes ->
            out.putNextEntry(new ZipEntry(name))
            out.write(bytes)
        }
    }
}

// a small repository. hidden are the classes that the source jar doesn't get, without null there is no source jar
def libraries = new File(basedir, 'libraries')
def library = { String name, String version, Map<String, String> sources, Set<String> hidden, String dependency = '' ->
    def directory = new File(libraries, "com/example/hidden/$name/$version")
    directory.mkdirs()
    new File(directory, "$name-${version}.pom").text = """<project>
  <modelVersion>4.0.0</modelVersion>
  <groupId>com.example.hidden</groupId>
  <artifactId>$name</artifactId>
  <version>$version</version>
  <dependencies>$dependency</dependencies>
</project>
"""
    def work = new File(basedir, "work/$name-$version")
    def files = sources.collect { path, text ->
        def file = new File(work, "src/$path")
        file.parentFile.mkdirs()
        file.text = text
        file.path
    }
    def classes = new File(work, 'classes')
    classes.mkdirs()
    if (files) {
        def options = ['-g', '-proc:none', '-d', classes.path] + files
        assert ToolProvider.systemJavaCompiler.run(null, null, null, options as String[]) == 0
    }
    def compiled = [:]
    classes.eachFileRecurse { if (it.file) compiled[classes.toURI().relativize(it.toURI()).path] = it.bytes }
    zip(new File(directory, "$name-${version}.jar"), compiled)
    if (hidden != null) {
        zip(new File(directory, "$name-$version-sources.jar"),
                sources.findAll { !hidden.contains(it.key) }.collectEntries { path, text -> [path, text.bytes] })
    }
}
def dependency = { String name, String version ->
    "<dependency><groupId>com.example.hidden</groupId><artifactId>$name</artifactId><version>$version</version></dependency>"
}

def texts = ['text/Texts.java': 'package text; public class Texts { interface Part {} Runnable run = () -> {}; }']
def updater = ['text/Updater.java': 'package text; class Updater { }']
// the starter has no class, like the ones of spring boot
library('text-tools', '1.4.1', texts, [] as Set)
library('text-tools', '1.4.2', texts + updater, ['text/Updater.java'] as Set)
library('report-starter', '1.0.0', [:], null, dependency('text-tools', '1.4.1'))
library('report-starter', '1.1.0', [:], null, dependency('text-tools', '1.4.2'))
library('without-source', '1.0.0', texts, null)
library('without-source', '1.0.1', texts + updater, null)
library('new-one', '2.0.0', texts + updater, ['text/Updater.java'] as Set)

change('pom.xml') { it.replace('LIBRARIES', libraries.toURI().toString()) }
new File(basedir, '.gitignore').text = 'target/\nlibraries/\nwork/\nbuild.log\n'
git('init', '-q', '-b', 'main')
git('add', '-A')
git('commit', '-q', '-m', 'feat: old versions')
git('switch', '-q', '-c', 'update')

// only the bom gets other versions, the way a bot would do it
change('bom/pom.xml') {
    it.replace('<version>1.0.0</version>\n      </dependency>\n      <dependency>', '<version>1.1.0</version>\n      </dependency>\n      <dependency>')
            .replace('<artifactId>without-source</artifactId>\n        <version>1.0.0', '<artifactId>without-source</artifactId>\n        <version>1.0.1')
}
change('app/pom.xml') {
    it.replace('  </dependencies>\n</project>', '    ' + dependency('new-one', '2.0.0') + '\n  </dependencies>\n</project>')
}
git('commit', '-q', '-a', '-m', 'build: newer versions')
return true
