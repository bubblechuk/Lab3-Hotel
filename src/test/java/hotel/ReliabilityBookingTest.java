package hotel;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.Calendar;
import java.util.Date;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReliabilityTests {

    private BookingRepository repository;
    private SimpleMeterRegistry meterRegistry;
    private ApplicationConfig configWithMaxGuests4;
    private BookingService bookingService;

    @BeforeEach
    void setUp() {
        repository = new BookingRepository();
        meterRegistry = new SimpleMeterRegistry();
        configWithMaxGuests4 = new ApplicationConfig("test", 4, 1, 8082, "test-admin-token");
        bookingService = new BookingService(repository, meterRegistry, configWithMaxGuests4);
    }

    private Date date(int year, int month, int day) {
        Calendar cal = Calendar.getInstance();
        cal.set(year, month - 1, day, 0, 0, 0);
        cal.set(Calendar.MILLISECOND, 0);
        return cal.getTime();
    }

    @Test
    @DisplayName("Негативный тест 1: Отрицательное количество гостей отклоняется")
    void negativeGuestsCountRejected() {
        Date start = date(2026, 10, 1);
        Date end = date(2026, 10, 3);

        boolean result = bookingService.book(1, 101, -1, start, end);

        assertFalse(result);
        assertEquals(0, repository.getBookings().size());
    }

    @Test
    @DisplayName("Негативный тест 2: Нулевое количество гостей отклоняется")
    void zeroGuestsCountRejected() {
        Date start = date(2026, 10, 1);
        Date end = date(2026, 10, 3);

        boolean result = bookingService.book(1, 101, 0, start, end);

        assertFalse(result);
        assertEquals(0, repository.getBookings().size());
    }

    @Test
    @DisplayName("Негативный тест 3: Превышение лимита гостей в номере отклоняется")
    void exceedingMaxGuestsRejected() {
        Date start = date(2026, 10, 1);
        Date end = date(2026, 10, 3);

        boolean result = bookingService.book(1, 101, 5, start, end);

        assertFalse(result);
        assertEquals(0, repository.getBookings().size());
    }

    @Test
    @DisplayName("Негативный тест 4: Отказ при отсутствии свободного номера на пересекающиеся даты")
    void occupiedRoomRejected() {
        Date firstStart = date(2026, 10, 1);
        Date firstEnd = date(2026, 10, 5);
        assertTrue(bookingService.book(1, 101, 2, firstStart, firstEnd));

        Date secondStart = date(2026, 10, 3);
        Date secondEnd = date(2026, 10, 7);
        boolean secondResult = bookingService.book(2, 101, 2, secondStart, secondEnd);

        assertFalse(secondResult);
        assertEquals(1, repository.getBookings().size());
    }

    @Test
    @DisplayName("Негативный тест 5: Некорректные параметры и нарушение минимального срока проживания отклоняются")
    void invalidParametersAndMinStayRejected() {
        Date d1 = date(2026, 10, 1);
        Date d2 = date(2026, 10, 2);
        Date d5 = date(2026, 10, 5);

        ApplicationConfig minStay3Config = new ApplicationConfig(
                "test", 4, 3, 8082, "test-admin-token");
        BookingService minStayService = new BookingService(
                repository, meterRegistry, minStay3Config);

        assertFalse(minStayService.book(1, 101, 2, d1, d2));
        assertFalse(bookingService.book(1, 101, 2, d5, d1));
        assertFalse(bookingService.book(null, 101, 2, d1, d5));
        assertFalse(bookingService.book(1, 101, 2, null, d5));
        assertEquals(0, repository.getBookings().size());
    }

    @Test
    @DisplayName("Граничные значения guestsCount при лимите 4: -1, 0, 1, 4, 5")
    void boundaryValuesForGuestsCount() {
        Date start = date(2026, 10, 1);
        Date end = date(2026, 10, 2);

        assertFalse(bookingService.book(1, 101, -1, start, end));
        assertEquals(0, repository.getBookings().size());

        assertFalse(bookingService.book(1, 101, 0, start, end));
        assertEquals(0, repository.getBookings().size());

        assertTrue(bookingService.book(1, 101, 1, start, end));
        assertEquals(1, repository.getBookings().size());

        assertTrue(bookingService.book(2, 102, 4, start, end));
        assertEquals(2, repository.getBookings().size());

        assertFalse(bookingService.book(3, 103, 5, start, end));
        assertEquals(2, repository.getBookings().size());
    }

    @Test
    @DisplayName("Сохранение состояния репозитория до и после отклоненной операции")
    void stateRemainsUnchangedAfterRejectedBooking() {
        Date validStart = date(2026, 10, 1);
        Date validEnd = date(2026, 10, 4);
        assertTrue(bookingService.book(1, 101, 2, validStart, validEnd));

        int bookingsBefore = repository.getBookings().size();
        double totalOpsBefore = meterRegistry.get("application_operations_total").counter().count();
        double errorOpsBefore = meterRegistry.get("application_operations_error_total").counter().count();

        boolean rejected = bookingService.book(2, 102, 6, validStart, validEnd);

        assertFalse(rejected);

        int bookingsAfter = repository.getBookings().size();
        double totalOpsAfter = meterRegistry.get("application_operations_total").counter().count();
        double errorOpsAfter = meterRegistry.get("application_operations_error_total").counter().count();

        assertEquals(bookingsBefore, bookingsAfter);
        assertEquals(totalOpsBefore + 1.0, totalOpsAfter);
        assertEquals(errorOpsBefore + 1.0, errorOpsAfter);
    }

    @Test
    @DisplayName("Отказ NotificationService не создает некорректную бронь и фиксируется в метриках")
    void failingNotificationServiceDoesNotCorruptBooking() {
        SimpleMeterRegistry notifRegistry = new SimpleMeterRegistry();
        BookingRepository notifRepo = new BookingRepository();
        BookingService serviceWithFailingNotif = new BookingService(
                notifRepo,
                notifRegistry,
                configWithMaxGuests4,
                new FailingNotificationService());

        Date start = date(2026, 10, 1);
        Date end = date(2026, 10, 4);

        boolean booked = serviceWithFailingNotif.book(1, 101, 2, start, end);

        assertTrue(booked);
        assertEquals(1, notifRepo.getBookings().size());
        assertEquals(101, notifRepo.getBookings().get(0).getRoomId());
        assertEquals(1, notifRepo.getBookings().get(0).getGuestId());
        assertEquals(
                1.0,
                notifRegistry.get("hotel_notifications_error_total").counter().count());
        assertEquals(
                1.0,
                notifRegistry.get("application_errors_total").counter().count());
    }

    @Test
    @DisplayName("Восстановление работы после ошибки и сбоя уведомления")
    void recoveryAfterErrorAndNotificationFailure() {
        SimpleMeterRegistry recoveryRegistry = new SimpleMeterRegistry();
        BookingRepository recoveryRepo = new BookingRepository();
        BookingService service = new BookingService(
                recoveryRepo,
                recoveryRegistry,
                configWithMaxGuests4,
                new FailingNotificationService());

        Date start = date(2026, 10, 1);
        Date end = date(2026, 10, 3);

        assertTrue(service.book(1, 101, 2, start, end));
        assertEquals(1, recoveryRepo.getBookings().size());

        assertFalse(service.book(2, 102, 10, start, end));
        assertEquals(1, recoveryRepo.getBookings().size());

        assertTrue(service.book(2, 102, 2, start, end));
        assertEquals(2, recoveryRepo.getBookings().size());
    }
}