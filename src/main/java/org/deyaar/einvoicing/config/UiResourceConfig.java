package org.deyaar.einvoicing.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

@Configuration
public class UiResourceConfig implements WebMvcConfigurer {
    private final String uiFolder;

    public UiResourceConfig(@Value("${DEYAAR_UI_FOLDER:/opt/deyaar/ui}") String uiFolder) {
        this.uiFolder = uiFolder;
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        Path folder = Path.of(uiFolder);
        if (!Files.isRegularFile(folder.resolve("index.html"))) {
            return;
        }
        String location = folder.toUri().toString();
        if (!location.endsWith("/")) {
            location = location + "/";
        }
        registry.addResourceHandler("/**")
                .addResourceLocations(location)
                .resourceChain(true)
                .addResolver(new PathResourceResolver() {
                    @Override
                    protected Resource getResource(String resourcePath, Resource location) throws IOException {
                        if (resourcePath.equals("health")
                                || resourcePath.equals("api")
                                || resourcePath.startsWith("api/")) {
                            return null;
                        }
                        if (resourcePath == null || resourcePath.isBlank()) {
                            return location.createRelative("index.html");
                        }
                        Resource requested = location.createRelative(resourcePath);
                        if (requested.exists() && requested.isReadable() && requested.isFile()) {
                            return requested;
                        }
                        return location.createRelative("index.html");
                    }
                });
    }
}
