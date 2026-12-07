package com.linksnap.linksnap;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

/**
 * Keeps the README in step with the code: every endpoint must be in its endpoint table and
 * every {@code app.*} setting must be documented. Tests run from the project directory.
 */
class ReadmeTest {

    private static final Path README = Path.of("README.md");

    private static final Path APPLICATION_PROPERTIES = Path.of("src/main/resources/application.properties");

    private static final Pattern APP_PROPERTY_KEY = Pattern.compile("^(app\\.[^=:\\s]+)\\s*[=:]", Pattern.MULTILINE);

    private static String readme;

    @BeforeAll
    static void readReadme() throws IOException {
        readme = Files.readString(README, StandardCharsets.UTF_8);
    }

    @Test
    void isTitledLinkSnap() {
        assertThat(readme.lines().findFirst()).hasValue("# LinkSnap");
    }

    @Test
    void cloneInstructionsEnterTheDirectoryTheyCloneInto() {
        Matcher clone = Pattern.compile("git clone (\\S+) (\\S+)\\R+cd (\\S+)").matcher(readme);

        assertThat(clone.find()).as("a `git clone <url> <dir>` followed by `cd <dir>`").isTrue();
        assertThat(clone.group(1)).startsWith("https://github.com/").endsWith(".git");
        assertThat(clone.group(3)).isEqualTo(clone.group(2));
    }

    @Test
    void everyEndpointIsInTheEndpointTable() throws Exception {
        List<String> endpoints = endpoints();

        assertThat(endpoints).as("endpoints found by scanning the controllers").isNotEmpty();
        for (String endpoint : endpoints) {
            String method = endpoint.substring(0, endpoint.indexOf(' '));
            String path = endpoint.substring(endpoint.indexOf(' ') + 1);
            Pattern row = Pattern.compile(
                    "^\\|\\s*" + method + "\\s*\\|\\s*`" + Pattern.quote(path) + "`\\s*\\|", Pattern.MULTILINE);

            assertThat(row.matcher(readme).find()).as("README endpoint table row for %s", endpoint).isTrue();
        }
    }

    @Test
    void everyAppSettingIsDocumented() throws IOException {
        Matcher key = APP_PROPERTY_KEY.matcher(Files.readString(APPLICATION_PROPERTIES, StandardCharsets.UTF_8));
        List<String> keys = new ArrayList<>();
        while (key.find()) {
            keys.add(key.group(1));
        }

        assertThat(keys).as("app.* keys in application.properties").isNotEmpty();
        for (String name : keys) {
            assertThat(readme).as("README documents %s", name).contains("`" + name + "`");
        }
    }

    /** "METHOD /path" for every handler method of every {@code @RestController}. */
    private static List<String> endpoints() throws ClassNotFoundException {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));

        List<String> endpoints = new ArrayList<>();
        for (BeanDefinition candidate : scanner.findCandidateComponents(LinksnapApplication.class.getPackageName())) {
            Class<?> controller = ClassUtils.forName(candidate.getBeanClassName(), ReadmeTest.class.getClassLoader());
            RequestMapping classMapping = AnnotatedElementUtils.findMergedAnnotation(controller, RequestMapping.class);
            String prefix = classMapping == null || classMapping.path().length == 0 ? "" : classMapping.path()[0];

            for (Method handler : controller.getDeclaredMethods()) {
                RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(handler, RequestMapping.class);
                if (mapping == null) {
                    continue;
                }
                for (String path : mapping.path()) {
                    for (RequestMethod method : mapping.method()) {
                        endpoints.add(method.name() + " " + prefix + path);
                    }
                }
            }
        }
        return endpoints;
    }
}
