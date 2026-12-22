package com.linksnap.linksnap.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.linksnap.linksnap.controller.UrlController;
import com.linksnap.linksnap.service.UrlService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;

/**
 * The GeoIP2 library brings Jackson 2 onto the classpath. API responses must still be
 * written by Spring Boot's Jackson 3 converter, configured by Spring Boot; a Jackson 2
 * converter would silently use different defaults.
 */
@WebMvcTest(UrlController.class)
@Import(ClockConfig.class)
class JsonLibraryTest {

    @MockitoBean
    private UrlService urlService;

    @Autowired
    private RequestMappingHandlerAdapter handlerAdapter;

    @Test
    void responsesAreWrittenWithJackson3Only() {
        List<String> converters = handlerAdapter.getMessageConverters().stream()
                .map(converter -> converter.getClass().getName())
                .toList();

        assertThat(converters).contains("org.springframework.http.converter.json.JacksonJsonHttpMessageConverter");
        assertThat(converters).noneMatch(name -> name.contains("Jackson2"));
    }
}
