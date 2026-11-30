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
        System.out.println("Активное окружение: " + config.getEnvironment());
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
        Date day4 = createDate(2026, 10, 4); // 3 суток
        Date day5 = createDate(2026, 10, 5); // 4 суток

        // 1. Успешное бронирование (2 гостя, 3 суток — подходит для dev и test)
        boolean validBooking = bookingService.book(1, 101, 2, day1, day4);
        System.out.println("Успешная бронь (комната 101, 2 гостя, 3 суток): " + validBooking);

        // 2. Проверка отказа по вместимости (3 гостя: в dev при лимите 2 будет false, в test при лимите 4 — true)
        boolean capacityBooking = bookingService.book(2, 102, 3, day1, day4);
        System.out.println("Бронь с 3 гостями (комната 102, 3 суток): " + capacityBooking);

        // 3. Проверка отказа по минимальному сроку (1 сутки: в dev при минимуме 1 будет true, в test при минимуме 3 — false)
        boolean minStayBooking = bookingService.book(3, 103, 2, day1, day2);
        System.out.println("Бронь на 1 сутки (комната 103, 2 гостя): " + minStayBooking);

        // 4. Административная отмена первой брони с использованием секретного токена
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