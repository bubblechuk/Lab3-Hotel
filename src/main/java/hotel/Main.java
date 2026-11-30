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

public class Main {

    public static void main(String[] args) throws IOException {
        ApplicationConfig config = ApplicationConfig.load();
        System.out.println("=== Запуск системы бронирования [" + config.getEnvironment() + "] ===");
        System.out.println("Лимит активных броней на гостя: "
                + config.getMaxActiveBookingsPerGuest()
                + ", отмена разрешена: " + config.isAllowCancellation());

        IBookingRepository repository = new BookingRepository();
        PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        BookingService bookingService = new BookingService(repository, registry, config);

        HttpServer server = HttpServer.create(new InetSocketAddress(config.getMetricsPort()), 0);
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

        Date start = createDate(2026, 10, 1);
        Date end = createDate(2026, 10, 5);

        // Демонстрация влияния конфигурации: две брони подряд на одного и того же гостя (guestId=1)
        boolean firstBooking = bookingService.book(1, 101, start, end);
        boolean secondBooking = bookingService.book(1, 102, start, end);
        System.out.println("Бронь 1 (guestId=1, room=101): " + firstBooking);
        System.out.println("Бронь 2 (guestId=1, room=102): " + secondBooking);

        // Демонстрация влияния параметра allow.cancellation
        boolean canceled = bookingService.unBook(1, 101);
        System.out.println("Отмена брони (guestId=1, room=101): " + canceled);

        runConsoleMenu(bookingService, server);
    }

    private static void runConsoleMenu(BookingService bookingService, HttpServer server) {
        int nextRoomId = 200;
        Date start = createDate(2026, 10, 1);
        Date end = createDate(2026, 10, 5);
        Date startOccupied = createDate(2026, 10, 3);
        Date endOccupied = createDate(2026, 10, 12);

        try (Scanner scanner = new Scanner(System.in)) {
            boolean running = true;
            while (running) {
                if (!scanner.hasNextLine()) {
                    server.stop(0);
                    break;
                }
                System.out.println("\nВыберите действие: 1 - бронь для guestId=1 (проверка лимита), "
                        + "2 - бронь занятого номера 101, 3 - отмена брони guestId=1, "
                        + "4 - ошибка дат, 0 - выход:");
                String choice = scanner.nextLine().trim();
                switch (choice) {
                    case "1":
                        int room = nextRoomId++;
                        boolean ok = bookingService.book(1, room, start, end);
                        System.out.println("Бронь комнаты " + room + " для guestId=1: " + ok);
                        break;
                    case "2":
                        boolean occupied = bookingService.book(2, 101, startOccupied, endOccupied);
                        System.out.println("Бронь занятого номера: " + occupied);
                        break;
                    case "3":
                        boolean unbooked = bookingService.unBook(1, 102);
                        System.out.println("Отмена брони guestId=1 (room=102): " + unbooked);
                        break;
                    case "4":
                        boolean err = bookingService.book(3, 105, end, start);
                        System.out.println("Бронь с ошибкой дат: " + err);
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