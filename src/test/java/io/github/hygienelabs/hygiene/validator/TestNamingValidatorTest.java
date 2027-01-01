package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.HygieneConfiguration;
import org.apache.maven.model.Build;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static io.github.hygienelabs.hygiene.TestProjects.context;
import static io.github.hygienelabs.hygiene.TestProjects.project;
import static io.github.hygienelabs.hygiene.TestProjects.write;
import static org.assertj.core.api.Assertions.assertThat;

class TestNamingValidatorTest {

    private static final String TEST_METHOD = "@org.junit.jupiter.api.Test void f() { }";

    @TempDir
    Path root;

    private final TestNamingValidator validator = new TestNamingValidator();

    private static HygieneConfiguration enabled() {
        HygieneConfiguration cfg = new HygieneConfiguration();
        cfg.setCheckTestNaming(true);
        return cfg;
    }

    private List<Finding> check(MavenProject project) {
        return validator.validate(context(project, enabled()));
    }

    private static Plugin plugin(MavenProject project, String artifactId) {
        if (project.getBuild() == null) project.getModel().setBuild(new Build());
        Plugin plugin = new Plugin();
        plugin.setArtifactId(artifactId);
        project.getBuild().addPlugin(plugin);
        return plugin;
    }

    private static void plugin(MavenProject project, String artifactId, String include, String exclude) {
        if (project.getBuild() == null) project.getModel().setBuild(new Build());
        Plugin plugin = new Plugin();
        plugin.setArtifactId(artifactId);
        Xpp3Dom configuration = new Xpp3Dom("configuration");
        if (include != null) {
            Xpp3Dom includes = new Xpp3Dom("includes");
            Xpp3Dom entry = new Xpp3Dom("include");
            entry.setValue(include);
            includes.addChild(entry);
            configuration.addChild(includes);
        }
        if (exclude != null) {
            Xpp3Dom excludes = new Xpp3Dom("excludes");
            Xpp3Dom entry = new Xpp3Dom("exclude");
            entry.setValue(exclude);
            excludes.addChild(entry);
            configuration.addChild(excludes);
        }
        plugin.setConfiguration(configuration);
        project.getBuild().addPlugin(plugin);
    }

    @Test
    void offByDefault() throws Exception {
        write(root, "src/test/java/shop/PaymentTest1.java", "class PaymentTest1 { " + TEST_METHOD + " }");

        assertThat(validator.validate(context(root))).isEmpty();
        assertThat(validator.validate(context(root, enabled()))).hasSize(1);
    }

    @Test
    void nameSurefireRunsPasses() throws Exception {
        write(root, "src/test/java/shop/PaymentTest.java", "class PaymentTest { " + TEST_METHOD + " }");

        assertThat(check(project(root))).isEmpty();
    }

    @Test
    void suffixedNameIsReported() throws Exception {
        write(root, "src/test/java/shop/PaymentTest1.java", "class PaymentTest1 { " + TEST_METHOD + " }");

        List<Finding> findings = check(project(root));

        assertThat(findings).hasSize(1);
        assertThat(findings.get(0).ruleId()).isEqualTo("HM-BLD-004");
        assertThat(findings.get(0).message())
                .contains("PaymentTest1")
                .contains("src/test/java/shop/PaymentTest1.java");
    }

    @Test
    void integrationTestWithoutFailsafeIsReported() throws Exception {
        write(root, "src/test/java/shop/CheckoutIT.java", "class CheckoutIT { " + TEST_METHOD + " }");

        List<Finding> findings = check(project(root));

        assertThat(findings).hasSize(1);
        assertThat(findings.get(0).message()).contains("Failsafe plugin");
    }

    @Test
    void integrationTestWithFailsafePasses() throws Exception {
        write(root, "src/test/java/shop/CheckoutIT.java", "class CheckoutIT { " + TEST_METHOD + " }");
        MavenProject project = project(root);
        plugin(project, "maven-failsafe-plugin", null, null);

        assertThat(check(project)).isEmpty();
    }

    @Test
    void abstractClassIsNeverReported() throws Exception {
        write(root, "src/test/java/shop/PaymentTest1.java",
                "abstract class PaymentTest1 { " + TEST_METHOD + " }");

        assertThat(check(project(root))).isEmpty();
    }

    @Test
    void classWithoutTestMethodsIsNotReported() throws Exception {
        write(root, "src/test/java/shop/PaymentTest1.java", "class PaymentTest1 { void f() { } }");

        assertThat(check(project(root))).isEmpty();
    }

    @Test
    void configuredIncludesCount() throws Exception {
        write(root, "src/test/java/shop/PaymentTest.java", "class PaymentTest { " + TEST_METHOD + " }");
        write(root, "src/test/java/shop/PaymentCheck.java", "class PaymentCheck { " + TEST_METHOD + " }");
        MavenProject project = project(root);
        plugin(project, "maven-surefire-plugin", "**/*Check.java", null);

        List<Finding> findings = check(project);

        assertThat(findings).hasSize(1);
        assertThat(findings.get(0).message()).contains("PaymentTest.java");
    }

    @Test
    void configuredExcludesCount() throws Exception {
        write(root, "src/test/java/shop/PaymentTest.java", "class PaymentTest { " + TEST_METHOD + " }");
        MavenProject project = project(root);
        plugin(project, "maven-surefire-plugin", null, "**/*Test.java");

        assertThat(check(project)).hasSize(1);
    }

    // the reviewer's case: an include with a folder matches the path inside the test source root,
    // not just the file name
    @Test
    void anIncludeWithAFolderMatchesThePathInTheTestSourceRoot() throws Exception {
        write(root, "src/test/java/shop/unit/PaymentCheck.java", "class PaymentCheck { " + TEST_METHOD + " }");
        MavenProject project = project(root);
        plugin(project, "maven-surefire-plugin", "**/unit/**/*.java", null);

        assertThat(check(project)).isEmpty();
    }

    @Test
    void anExcludeWithAFolderMatchesThePathInTheTestSourceRoot() throws Exception {
        write(root, "src/test/java/shop/slow/PaymentTest.java", "class PaymentTest { " + TEST_METHOD + " }");
        MavenProject project = project(root);
        plugin(project, "maven-surefire-plugin", null, "**/slow/**");

        List<Finding> findings = check(project);

        assertThat(findings).hasSize(1);
        assertThat(findings.get(0).message()).contains("PaymentTest.java");
    }

    @Test
    void includesInAnExecutionCount() throws Exception {
        write(root, "src/test/java/shop/PaymentCheck.java", "class PaymentCheck { " + TEST_METHOD + " }");
        MavenProject project = project(root);
        Plugin plugin = plugin(project, "maven-surefire-plugin");
        PluginExecution execution = new PluginExecution();
        execution.setId("second-run");
        Xpp3Dom configuration = new Xpp3Dom("configuration");
        Xpp3Dom includes = new Xpp3Dom("includes");
        Xpp3Dom entry = new Xpp3Dom("include");
        entry.setValue("**/*Check.java");
        includes.addChild(entry);
        configuration.addChild(includes);
        execution.setConfiguration(configuration);
        plugin.addExecution(execution);

        assertThat(check(project)).isEmpty();
    }

    // each test run decides on its own: an include of one run does not switch off the default
    // names of the run that the pom does not configure
    @Test
    void anExecutionReplacesTheDefaultNamesOfThePlugin() throws Exception {
        write(root, "src/test/java/shop/PaymentTest.java", "class PaymentTest { " + TEST_METHOD + " }");
        MavenProject project = project(root);
        Plugin plugin = plugin(project, "maven-surefire-plugin");
        plugin.addExecution(executionWith("second-run", "**/*Check.java", null));

        assertThat(check(project)).hasSize(1);
    }

    @Test
    void theExcludesOfThePluginCountForAnExecutionThatSetsNone() throws Exception {
        write(root, "src/test/java/shop/slow/PaymentTest.java", "class PaymentTest { " + TEST_METHOD + " }");
        MavenProject project = project(root);
        plugin(project, "maven-surefire-plugin", null, "**/slow/**");
        Plugin plugin = project.getBuild().getPlugins().get(0);
        plugin.addExecution(executionWith("second-run", null, null));

        assertThat(check(project)).hasSize(1);
    }

    @Test
    void anExcludeOfThePluginItselfCountsForEveryRun() throws Exception {
        write(root, "src/test/java/shop/slow/PaymentTest.java", "class PaymentTest { " + TEST_METHOD + " }");
        MavenProject project = project(root);
        plugin(project, "maven-surefire-plugin", null, "**/slow/**");

        assertThat(check(project)).hasSize(1);
    }

    private static PluginExecution executionWith(String id, String include, String exclude) {
        PluginExecution execution = new PluginExecution();
        execution.setId(id);
        Xpp3Dom configuration = new Xpp3Dom("configuration");
        if (include != null) {
            Xpp3Dom includes = new Xpp3Dom("includes");
            Xpp3Dom entry = new Xpp3Dom("include");
            entry.setValue(include);
            includes.addChild(entry);
            configuration.addChild(includes);
        }
        if (exclude != null) {
            Xpp3Dom excludes = new Xpp3Dom("excludes");
            Xpp3Dom entry = new Xpp3Dom("exclude");
            entry.setValue(exclude);
            excludes.addChild(entry);
            configuration.addChild(excludes);
        }
        execution.setConfiguration(configuration);
        return execution;
    }

    // a module checks its own test folders, so a class of another module is not reported here
    @Test
    void onlyTheTestSourceRootsOfTheProjectAreScanned() throws Exception {
        write(root, "module-a/src/test/java/shop/PaymentTest.java", "class PaymentTest { " + TEST_METHOD + " }");
        write(root, "module-b/src/test/java/shop/PaymentTest1.java", "class PaymentTest1 { " + TEST_METHOD + " }");
        MavenProject project = project(root);
        project.addTestCompileSourceRoot(root.resolve("module-a/src/test/java").toString());

        assertThat(check(project)).isEmpty();
    }

    @Test
    void aClassIsReportedOnceInItsOwnModule() throws Exception {
        write(root, "module-a/src/test/java/shop/PaymentTest1.java", "class PaymentTest1 { " + TEST_METHOD + " }");
        MavenProject project = project(root);
        project.addTestCompileSourceRoot(root.resolve("module-a/src/test/java").toString());

        List<Finding> findings = check(project);

        assertThat(findings).hasSize(1);
        assertThat(findings.get(0).message()).contains("module-a/src/test/java/shop/PaymentTest1.java");
    }

    @Test
    void testClassInMainSourcesIsNotReported() throws Exception {
        write(root, "src/main/java/shop/PaymentTest1.java", "class PaymentTest1 { " + TEST_METHOD + " }");

        assertThat(check(project(root))).isEmpty();
    }

    // what counts as a test class

    @Test
    void testMethodInACommentIsNotATestClass() throws Exception {
        write(root, "src/test/java/shop/PaymentHelper1.java",
                "// @Test void f() { }\nclass PaymentHelper1 { }");

        assertThat(check(project(root))).isEmpty();
    }

    @Test
    void testMethodInAStringIsNotATestClass() throws Exception {
        write(root, "src/test/java/shop/PaymentHelper1.java",
                "class PaymentHelper1 { String s = \"@Test void f() { }\"; }");

        assertThat(check(project(root))).isEmpty();
    }

    @Test
    void anInterfaceWithTestMethodsIsNotReported() throws Exception {
        write(root, "src/test/java/shop/PaymentContract1.java",
                "interface PaymentContract1 { " + TEST_METHOD + " }");

        assertThat(check(project(root))).isEmpty();
    }

    @Test
    void anAnnotationWithTestMethodsIsNotReported() throws Exception {
        write(root, "src/test/java/shop/PaymentMarker1.java",
                "@interface PaymentMarker1 { " + TEST_METHOD + " }");

        assertThat(check(project(root))).isEmpty();
    }

    @Test
    void anAbstractTopLevelClassIsNotReported() throws Exception {
        write(root, "src/test/java/shop/PaymentBase1.java",
                "abstract class PaymentBase1 { " + TEST_METHOD + " }");

        assertThat(check(project(root))).isEmpty();
    }

    @Test
    void aNestedAbstractClassDoesNotHideTheTestClass() throws Exception {
        write(root, "src/test/java/shop/PaymentTest1.java",
                "class PaymentTest1 { " + TEST_METHOD + " abstract static class Base { } }");

        assertThat(check(project(root))).hasSize(1);
    }

    // which names the runs of the build use

    @Test
    void aClassFileIncludePicksTheClass() throws Exception {
        write(root, "src/test/java/shop/PaymentCheck.java", "class PaymentCheck { " + TEST_METHOD + " }");
        MavenProject project = project(root);
        plugin(project, "maven-surefire-plugin", "**/*Check.class", null);

        assertThat(check(project)).isEmpty();
    }

    @Test
    void anIncludeWithoutASuffixReportsNothing() throws Exception {
        write(root, "src/test/java/shop/PaymentTest1.java", "class PaymentTest1 { " + TEST_METHOD + " }");
        MavenProject project = project(root);
        plugin(project, "maven-surefire-plugin", "**/*Check", null);

        assertThat(check(project)).isEmpty();
    }

    @Test
    void aNegatedIncludeTakesTheClassAway() throws Exception {
        write(root, "src/test/java/shop/SlowPaymentTest.java", "class SlowPaymentTest { " + TEST_METHOD + " }");
        MavenProject project = project(root);
        plugin(project, "maven-surefire-plugin", "**/*Test.java,!**/Slow*.java", null);

        assertThat(check(project)).hasSize(1);
    }

    @Test
    void anIncludeWeCannotReadReportsNothing() throws Exception {
        write(root, "src/test/java/shop/PaymentTest1.java", "class PaymentTest1 { " + TEST_METHOD + " }");
        MavenProject project = project(root);
        plugin(project, "maven-surefire-plugin", "%regex[.*Check.*]", null);

        assertThat(check(project)).isEmpty();
    }

    @Test
    void aRunWithOnlyExclusionsRunsEveryOtherClass() throws Exception {
        write(root, "src/test/java/shop/PaymentTest1.java", "class PaymentTest1 { " + TEST_METHOD + " }");
        MavenProject project = project(root);
        plugin(project, "maven-surefire-plugin", "!**/Slow*.java", null);

        assertThat(check(project)).isEmpty();
    }

    @Test
    void anIncludeWithoutAFolderIsFoundInEveryPackage() throws Exception {
        write(root, "src/test/java/shop/PayCheck.java", "class PayCheck { " + TEST_METHOD + " }");
        MavenProject project = project(root);
        plugin(project, "maven-surefire-plugin", "PayCheck.java", null);

        assertThat(check(project)).isEmpty();
    }
}
