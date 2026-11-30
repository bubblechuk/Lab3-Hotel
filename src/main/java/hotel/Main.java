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
        System.out.println("Макс. гостей в номере: " + config.getMaxGuestsPerRoom()
                + ", мин. срок проживания (суток): " + config.getMinStayDays());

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

        Date day1 = createDate(2026, 10, 1);
        Date day2 = createDate(2026, 10, 2); // 1 сутки
        Date day5 = createDate(2026, 10, 5); // 4 суток

        // 1. Бронь на 1 сутки для 2 гостей (в dev пройдет, в test отклонится по сроку < 3 суток)
        boolean shortStayBooking = bookingService.book(1, 101, 2, day1, day2);
        System.out.println("Бронь 1 (2 гостя, 1 сутки): " + shortStayBooking);

        // 2. Бронь на 4 суток для 3 гостей (в dev отклонится по вместимости > 2, в test пройдет)
        boolean groupBooking = bookingService.book(2, 102, 3, day1, day5);
        System.out.println("Бронь 2 (3 гостя, 4 суток): " + groupBooking);

        // 3. Административная отмена с использованием секретного токена
        int roomToCancel = shortStayBooking ? 101 : 102;
        int guestToCancel = shortStayBooking ? 1 : 2;
        boolean adminCanceled = bookingService.unBook(guestToCancel, roomToCancel);
        System.out.println("Административная отмена брони (room=" + roomToCancel + "): "
                + adminCanceled);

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