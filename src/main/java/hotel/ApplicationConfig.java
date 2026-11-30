package hotel;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ApplicationConfig {

    private static final Logger LOGGER = LoggerFactory.getLogger(ApplicationConfig.class);
    private static final String DEFAULT_CONFIG_PATH = "config/dev.properties";

    private final String environment;
    private final int maxActiveBookingsPerGuest;
    private final boolean allowCancellation;
    private final int metricsPort;

    public ApplicationConfig() {
        this("dev", 5, true, 8081);
    }

    public ApplicationConfig(
            String environment,
            int maxActiveBookingsPerGuest,
            boolean allowCancellation,
            int metricsPort) {
        if (environment == null || environment.trim().isEmpty()) {
            throw new IllegalArgumentException("Environment name must not be empty");
        }
        if (maxActiveBookingsPerGuest <= 0) {
            throw new IllegalArgumentException(
                    "booking.max.active.per.guest must be greater than 0");
        }
        if (metricsPort < 1024 || metricsPort > 65535) {
            throw new IllegalArgumentException("metrics.port must be in range 1024..65535");
        }
        this.environment = environment.trim();
        this.maxActiveBookingsPerGuest = maxActiveBookingsPerGuest;
        this.allowCancellation = allowCancellation;
        this.metricsPort = metricsPort;
    }

    public static String resolveConfigPath() {
        String sysProp = System.getProperty("app.config");
        if (sysProp != null && !sysProp.trim().isEmpty()) {
            return sysProp.trim();
        }
        String envVar = System.getenv("APP_CONFIG");
        if (envVar != null && !envVar.trim().isEmpty()) {
            return envVar.trim();
        }
        return DEFAULT_CONFIG_PATH;
    }

    public static ApplicationConfig load() {
        String configPathStr = resolveConfigPath();
        Path path = Paths.get(configPathStr);

        if (!Files.exists(path) || !Files.isRegularFile(path)) {
            LOGGER.error("Configuration file not found: {}", path.toAbsolutePath());
            throw new IllegalStateException(
                    "Configuration file not found: " + path.toAbsolutePath());
        }

        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(path)) {
            properties.load(input);
        } catch (IOException e) {
            LOGGER.error("Failed to read configuration file: {}", path.toAbsolutePath(), e);
            throw new IllegalStateException("Failed to read configuration file: " + path, e);
        }

        String env = getRequiredProperty(properties, "app.environment");
        int maxActive = parseIntProperty(properties, "booking.max.active.per.guest");
        boolean allowCancel = parseBooleanProperty(properties, "booking.allow.cancellation");
        int port = parseIntProperty(properties, "metrics.port");

        ApplicationConfig config = new ApplicationConfig(env, maxActive, allowCancel, port);
        LOGGER.info(
                "Loaded configuration from '{}': environment={}, maxActivePerGuest={}, "
                        + "allowCancellation={}, metricsPort={}",
                configPathStr,
                config.environment,
                config.maxActiveBookingsPerGuest,
                config.allowCancellation,
                config.metricsPort);
        return config;
    }

    private static String getRequiredProperty(Properties props, String key) {
        String value = props.getProperty(key);
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("Missing required configuration property: " + key);
        }
        return value.trim();
    }

    private static int parseIntProperty(Properties props, String key) {
        String raw = getRequiredProperty(props, key);
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(
                    "Invalid integer value for property '" + key + "': " + raw, e);
        }
    }

    private static boolean parseBooleanProperty(Properties props, String key) {
        String raw = getRequiredProperty(props, key);
        if (!"true".equalsIgnoreCase(raw) && !"false".equalsIgnoreCase(raw)) {
            throw new IllegalArgumentException(
                    "Invalid boolean value for property '" + key + "': " + raw);
        }
        return Boolean.parseBoolean(raw);
    }

    public String getEnvironment() {
        return environment;
    }

    public int getMaxActiveBookingsPerGuest() {
        return maxActiveBookingsPerGuest;
    }

    public boolean isAllowCancellation() {
        return allowCancellation;
    }

    public int getMetricsPort() {
        return metricsPort;
    }
}
