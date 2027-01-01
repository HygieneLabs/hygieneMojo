package io.github.hygienelabs.hygiene.validator;

import io.github.hygienelabs.hygiene.model.Finding;
import io.github.hygienelabs.hygiene.model.HygieneConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.file.Path;
import java.util.List;

import static io.github.hygienelabs.hygiene.TestProjects.context;
import static io.github.hygienelabs.hygiene.TestProjects.write;
import static org.assertj.core.api.Assertions.assertThat;

class SbomExistenceValidatorTest {

    @TempDir
    Path root;

    private final HygieneConfiguration cfg = new HygieneConfiguration();

    @BeforeEach
    void enable() {
        cfg.setValidateSbom(true);
    }

    private List<String> rules() {
        return new SbomExistenceValidator().validate(context(root, cfg)).stream().map(Finding::ruleId).toList();
    }

    @Test
    void doesNothingUnlessEnabled() {
        cfg.setValidateSbom(false);
        assertThat(rules()).isEmpty();
    }

    @Test
    void missingSbomIsReported() {
        assertThat(rules()).containsExactly("HM-GOV-004");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "target/bom.json | {\"components\":[{\"name\":\"a\"}]}",
            "target/sbom.json | {\"packages\":[{\"name\":\"a\"}]}",
            "target/classes/META-INF/sbom/application.cdx.json | {\"components\":[{}]}",
            "target/bom.xml | <bom><components>  <component type=\"library\"/></components></bom>",
            "target/sbom.xml | <c:bom><c:components><c:component/></c:components></c:bom>",
            "target/classes/META-INF/sbom/bom.xml | <Document><packages><package/></packages></Document>"
    })
    void sbomWithEntriesPasses(String path, String content) throws Exception {
        write(root, path, content);
        assertThat(rules()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', emptyValue = "", value = {
            "target/bom.json | ''",
            "target/bom.json | {\"components\":[]}",
            "target/bom.json | {\"metadata\":{\"component\":{\"name\":\"components\"}}}",
            "target/bom.json | not json",
            "target/bom.xml | ''",
            "target/bom.xml | <bom><metadata><component/></metadata><components/></bom>",
            "target/bom.xml | <bom><metadata><component/></metadata><components></components></bom>"
    })
    void emptyOrMalformedSbomIsReported(String path, String content) throws Exception {
        write(root, path, content);
        assertThat(rules()).containsExactly("HM-GOV-005");
    }

    @Test
    void goodSbomDoesNotHideABrokenOne() throws Exception {
        write(root, "target/bom.json", "{\"components\":[{\"name\":\"a\"}]}");
        write(root, "target/classes/META-INF/sbom/application.cdx.json", "{\"components\":[]}");

        assertThat(new SbomExistenceValidator().validate(context(root, cfg))).singleElement()
                .satisfies(f -> assertThat(f.message()).contains("application.cdx.json"));
    }

    @Test
    void spdxPluginFileInSiteIsFound() throws Exception {
        write(root, "target/site/com.example_shop-1.3.0.spdx.json", "{\"packages\":[{\"name\":\"shop\"}]}");

        assertThat(rules()).isEmpty();
    }

    @Test
    void sbomInConfiguredBuildDirectoryIsFound() throws Exception {
        write(root, "out/bom.json", "{\"components\":[{\"name\":\"a\"}]}");
        var ctx = context(root, cfg);
        ctx.getProject().getBuild().setDirectory(root.resolve("out").toString());

        assertThat(new SbomExistenceValidator().validate(ctx)).isEmpty();
    }
}
