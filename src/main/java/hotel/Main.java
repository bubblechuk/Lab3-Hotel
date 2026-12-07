package hotel;

import com.sun.net.httpserver.HttpServer;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.Date;
import java.util.Scanner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Main {

    private static final Logger LOGGER = LoggerFactory.getLogger(Main.class);

    public static void main(String[] args) {
        ApplicationConfig config;
        try {
            config = ApplicationConfig.load();
        } catch (RuntimeException e) {
            LOGGER.error("Configuration loading failed: {}", e.getMessage(), e);
            System.err.println("Configuration error: " + e.getMessage());
            System.exit(1);
            return;
        }

        System.out.println("Активное окружение: " + config.getEnvironment());
        System.out.println("Макс. гостей в номере: " + config.getMaxGuestsPerRoom()
                + ", мин. срок проживания (суток): " + config.getMinStayDays());

        IBookingRepository repository = new BookingRepository();
        PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        NotificationService notificationService = new ConsoleNotificationService();
        BookingService bookingService = new BookingService(
                repository, registry, config, notificationService);

        HttpServer server;
        try {
            server = HttpServer.create(new InetSocketAddress(config.getMetricsPort()), 0);
        } catch (IOException e) {
            LOGGER.error("Failed to start metrics HTTP server on port {}", config.getMetricsPort(), e);
            System.err.println("Metrics server error: " + e.getMessage());
            System.exit(1);
            return;
        }

        server.createContext("/metrics", exchange -> {
            String response = registry.scrape();
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set(
                    "Content-Type", "text/plain; version=0.0.4; charset=utf-8");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();

        Date day1 = createDate(2026, 10, 1);
        Date day2 = createDate(2026, 10, 2);
        Date day4 = createDate(2026, 10, 4);
        Date day5 = createDate(2026, 10, 5);

        boolean validBooking = bookingService.book(1, 101, 2, day1, day4);
        System.out.println("Успешная бронь (комната 101, 2 гостя, 3 суток): " + validBooking);

        boolean capacityBooking = bookingService.book(2, 102, 3, day1, day4);
        System.out.println("Бронь с 3 гостями (комната 102, 3 суток): " + capacityBooking);

        boolean minStayBooking = bookingService.book(3, 103, 2, day1, day2);
        System.out.println("Бронь на 1 сутки (комната 103, 2 гостя): " + minStayBooking);

        boolean adminCanceled = bookingService.unBook(1, 101);
        System.out.println("Административная отмена брони (комната 101): " + adminCanceled);

        runConsoleMenu(bookingService, server);
    }

    private static void runConsoleMenu(BookingService bookingService, HttpServer server) {
        int nextRoomId = 200;
        Date day1 = createDate(2026, 10, 1);
        Date day2 = createDate(2026, 10, 2);
        Date day5 = createDate(2026, 10, 5);

        try (Scanner scanner = new Scanner(System.in)) {
            boolean running = true;
            while (running) {
                if (!scanner.hasNextLine()) {
                    server.stop(0);
                    break;
                }
                System.out.println("\nВыберите действие: 1 - бронь на 1 сутки (2 гостя), "
                        + "2 - бронь на 4 суток (3 гостя), 3 - админ-отмена комнаты 200, 0 - выход:");
                String choice = scanner.nextLine().trim();
                switch (choice) {
                    case "1":
                        int roomShort = nextRoomId++;
                        boolean ok1 = bookingService.book(1, roomShort, 2, day1, day2);
                        System.out.println("Бронь комнаты " + roomShort + " (1 сутки, 2 гостя): " + ok1);
                        break;
                    case "2":
                        int roomGroup = nextRoomId++;
                        boolean ok2 = bookingService.book(2, roomGroup, 3, day1, day5);
                        System.out.println("Бронь комнаты " + roomGroup + " (4 суток, 3 гостя): " + ok2);
                        break;
                    case "3":
                        boolean unbooked = bookingService.unBook(1, 200);
                        System.out.println("Админ-отмена комнаты 200: " + unbooked);
                        break;
                    case "0":
                        server.stop(0);
                        running = false;
                        System.out.println("Сервер остановлен.");
                        break;
                    default:
                        System.out.println("Неизвестная команда.");
                        break;
                }
            }
        }
    }

    private static Date createDate(int year, int month, int day) {
        Calendar calendar = Calendar.getInstance();
        calendar.set(year, month - 1, day, 0, 0, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        return calendar.getTime();
    }
}