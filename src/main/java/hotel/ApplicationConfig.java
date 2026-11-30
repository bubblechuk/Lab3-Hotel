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
    private static final String SECRET_CONFIG_PATH = "config/secret.properties";

    private final String environment;
    private final int maxGuestsPerRoom;
    private final int minStayDays;
    private final int metricsPort;
    private final String adminToken;

    public ApplicationConfig() {
        this("dev", 4, 1, 8081, "default-test-token");
    }

    public ApplicationConfig(
            String environment,
            int maxGuestsPerRoom,
            int minStayDays,
            int metricsPort) {
        this(environment, maxGuestsPerRoom, minStayDays, metricsPort, "");
    }

    public ApplicationConfig(
            String environment,
            int maxGuestsPerRoom,
            int minStayDays,
            int metricsPort,
            String adminToken) {
        if (environment == null || environment.trim().isEmpty()) {
            throw new IllegalArgumentException("Environment name must not be empty");
        }
        if (maxGuestsPerRoom <= 0) {
            throw new IllegalArgumentException(
                    "booking.max.guests.per.room must be greater than 0");
        }
        if (minStayDays <= 0) {
            throw new IllegalArgumentException(
                    "booking.min.stay.days must be greater than 0");
        }
        if (metricsPort < 1024 || metricsPort > 65535) {
            throw new IllegalArgumentException("metrics.port must be in range 1024..65535");
        }
        this.environment = environment.trim();
        this.maxGuestsPerRoom = maxGuestsPerRoom;
        this.minStayDays = minStayDays;
        this.metricsPort = metricsPort;
        this.adminToken = adminToken == null ? "" : adminToken.trim();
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

    private static String resolveAdminToken() {
        String envToken = System.getenv("HOTEL_ADMIN_TOKEN");
        if (envToken != null && !envToken.trim().isEmpty()) {
            return envToken.trim();
        }
        Path secretPath = Paths.get(SECRET_CONFIG_PATH);
        if (Files.exists(secretPath) && Files.isRegularFile(secretPath)) {
            Properties secretProps = new Properties();
            try (InputStream input = Files.newInputStream(secretPath)) {
                secretProps.load(input);
                String fileToken = secretProps.getProperty("app.admin.token");
                if (fileToken != null && !fileToken.trim().isEmpty()) {
                    return fileToken.trim();
                }
            } catch (IOException e) {
                LOGGER.warn("Failed to read local secret file: {}", secretPath.toAbsolutePath(), e);
            }
        }
        return "";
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
        int maxGuests = parseIntProperty(properties, "booking.max.guests.per.room");
        int minDays = parseIntProperty(properties, "booking.min.stay.days");
        int port = parseIntProperty(properties, "metrics.port");
        String token = resolveAdminToken();

        ApplicationConfig config = new ApplicationConfig(env, maxGuests, minDays, port, token);
        boolean tokenConfigured = !config.adminToken.isEmpty();
        LOGGER.info(
                "Loaded configuration from '{}': environment={}, maxGuestsPerRoom={}, "
                        + "minStayDays={}, metricsPort={}, adminTokenConfigured={}",
                configPathStr,
                config.environment,
                config.maxGuestsPerRoom,
                config.minStayDays,
                config.metricsPort,
                tokenConfigured);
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

    public String getEnvironment() {
        return environment;
    }

    public int getMaxGuestsPerRoom() {
        return maxGuestsPerRoom;
    }

    public int getMinStayDays() {
        return minStayDays;
    }

    public int getMetricsPort() {
        return metricsPort;
    }

    public String getAdminToken() {
        return adminToken;
    }
}