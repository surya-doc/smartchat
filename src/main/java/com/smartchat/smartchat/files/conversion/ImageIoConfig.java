package com.smartchat.smartchat.files.conversion;

import jakarta.annotation.PostConstruct;
import org.springframework.context.annotation.Configuration;

import javax.imageio.ImageIO;

/**
 * ImageIO finds its format plugins (here: TwelveMonkeys' WebP reader) only through the class
 * loader of the thread that first touches it. Inside a Spring Boot jar that may not see the
 * app's libraries, so scan once at startup with the right class loader.
 */
@Configuration
public class ImageIoConfig {

    @PostConstruct
    void registerImageIoPlugins() {
        ImageIO.scanForPlugins();
        ImageIO.setUseCache(false); // decode in memory instead of writing temp files for every image
    }
}
