package hotel;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.Date;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class BookingService {

    private static final Logger LOGGER = LoggerFactory.getLogger(BookingService.class);

    private final IBookingRepository bookingRepository;
    private final ApplicationConfig config;
    private final NotificationService notificationService;
    private final Counter applicationErrorsTotal;

    private final Counter operationsTotal;
    private final Counter operationsSuccessTotal;
    private final Counter operationsErrorTotal;
    private final Counter bookingsTotal;
    private final Counter bookingsSuccessTotal;
    private final Counter bookingsOccupiedTotal;
    private final Counter bookingsErrorTotal;
    private final Counter notificationsErrorTotal;

    public BookingService(IBookingRepository bookingRepository) {
        this(
                bookingRepository,
                new SimpleMeterRegistry(),
                new ApplicationConfig(),
                new ConsoleNotificationService());
    }

    public BookingService(IBookingRepository bookingRepository, MeterRegistry meterRegistry) {
        this(
                bookingRepository,
                meterRegistry,
                new ApplicationConfig(),
                new ConsoleNotificationService());
    }

    public BookingService(
            IBookingRepository bookingRepository,
            MeterRegistry meterRegistry,
            ApplicationConfig config) {
        this(bookingRepository, meterRegistry, config, new ConsoleNotificationService());
    }

    public BookingService(
            IBookingRepository bookingRepository,
            MeterRegistry meterRegistry,
            ApplicationConfig config,
            NotificationService notificationService) {
        this.bookingRepository = bookingRepository;
        this.config = config;
        this.notificationService = notificationService != null
                ? notificationService
                : new ConsoleNotificationService();
        this.operationsTotal = Counter.builder("application_operations_total")
                .description("Total number of application operations")
                .register(meterRegistry);
        this.operationsSuccessTotal = Counter.builder("application_operations_success_total")
                .description("Total number of successful operations")
                .register(meterRegistry);
        this.operationsErrorTotal = Counter.builder("application_operations_error_total")
                .description("Total number of failed operations")
                .register(meterRegistry);
        this.bookingsTotal = Counter.builder("hotel_bookings_total")
                .description("Total number of room booking attempts")
                .register(meterRegistry);
        this.bookingsSuccessTotal = Counter.builder("hotel_bookings_success_total")
                .description("Total number of successful room bookings")
                .register(meterRegistry);
        this.bookingsOccupiedTotal = Counter.builder("hotel_bookings_occupied_total")
                .description("Total number of booking attempts for occupied rooms")
                .register(meterRegistry);
        this.bookingsErrorTotal = Counter.builder("hotel_bookings_error_total")
                .description("Total number of booking errors")
                .register(meterRegistry);
        this.applicationErrorsTotal = Counter.builder("application_errors_total")
                .description("Total number of detected errors and exceptions")
                .register(meterRegistry);
        this.notificationsErrorTotal = Counter.builder("hotel_notifications_error_total")
                .description("Total number of notification delivery errors")
                .register(meterRegistry);
    }

    public boolean book(Integer guestId, Integer roomId, Date startDate, Date endDate) {
        return book(guestId, roomId, 1, startDate, endDate);
    }

    public boolean book(
            Integer guestId,
            Integer roomId,
            int guestsCount,
            Date startDate,
            Date endDate) {
        operationsTotal.increment();
        bookingsTotal.increment();
        LOGGER.info(
                "Booking operation started: guestId={}, roomId={}, guestsCount={}, start={}, end={}",
                guestId,
                roomId,
                guestsCount,
                startDate,
                endDate);

        if (guestId == null
                || guestId <= 0
                || roomId == null
                || roomId <= 0
                || guestsCount <= 0
                || startDate == null
                || endDate == null
                || startDate.after(endDate)) {
            operationsErrorTotal.increment();
            applicationErrorsTotal.increment();
            bookingsErrorTotal.increment();
            LOGGER.warn(
                    "Invalid input data for booking: guestId={}, roomId={}, guestsCount={}",
                    guestId,
                    roomId,
                    guestsCount);
            return false;
        }

        if (guestsCount > config.getMaxGuestsPerRoom()) {
            operationsErrorTotal.increment();
            applicationErrorsTotal.increment();
            bookingsErrorTotal.increment();
            LOGGER.warn(
                    "Business rule violation: requested guests ({}) exceed max allowed ({}) for roomId={}",
                    guestsCount,
                    config.getMaxGuestsPerRoom(),
                    roomId);
            return false;
        }

        long diffMillis = endDate.getTime() - startDate.getTime();
        long stayDays = TimeUnit.DAYS.convert(diffMillis, TimeUnit.MILLISECONDS);
        if (stayDays < config.getMinStayDays()) {
            operationsErrorTotal.increment();
            applicationErrorsTotal.increment();
            bookingsErrorTotal.increment();
            LOGGER.warn(
                    "Business rule violation: stay duration ({} days) is less than minimum ({} days) for roomId={}",
                    stayDays,
                    config.getMinStayDays(),
                    roomId);
            return false;
        }

        try {
            boolean success = bookingRepository.book(guestId, roomId, startDate, endDate);
            if (!success) {
                operationsErrorTotal.increment();
                applicationErrorsTotal.increment();
                bookingsOccupiedTotal.increment();
                LOGGER.warn(
                        "Business rule violation: room {} is unavailable for requested dates (guestId={})",
                        roomId,
                        guestId);
                return false;
            }
            operationsSuccessTotal.increment();
            bookingsSuccessTotal.increment();
            LOGGER.info(
                    "Booking operation completed successfully: roomId={}, guestId={}, guestsCount={}, days={}",
                    roomId,
                    guestId,
                    guestsCount,
                    stayDays);
            sendBookingNotificationSafe(guestId, roomId, stayDays);
            return true;
        } catch (RuntimeException e) {
            operationsErrorTotal.increment();
            applicationErrorsTotal.increment();
            bookingsErrorTotal.increment();
            LOGGER.error(
                    "Exception occurred during booking operation for guestId={}, roomId={}",
                    guestId,
                    roomId,
                    e);
            return false;
        }
    }

    private void sendBookingNotificationSafe(Integer guestId, Integer roomId, long stayDays) {
        try {
            notificationService.sendNotification(
                    "Booking confirmed for guestId=" + guestId
                            + ", roomId=" + roomId
                            + ", days=" + stayDays);
        } catch (RuntimeException e) {
            applicationErrorsTotal.increment();
            notificationsErrorTotal.increment();
            LOGGER.error(
                    "Notification failed after booking for guestId={}, roomId={}",
                    guestId,
                    roomId,
                    e);
        }
    }

    public boolean unBook(Integer guestId, Integer roomId) {
        operationsTotal.increment();
        LOGGER.info("Cancellation operation started: guestId={}, roomId={}", guestId, roomId);

        if (guestId == null || guestId <= 0 || roomId == null || roomId <= 0) {
            operationsErrorTotal.increment();
            applicationErrorsTotal.increment();
            LOGGER.warn("Invalid input data for cancellation: guestId={}, roomId={}", guestId, roomId);
            return false;
        }

        if (config.getAdminToken() == null || config.getAdminToken().isEmpty()) {
            operationsErrorTotal.increment();
            applicationErrorsTotal.increment();
            LOGGER.warn(
                    "Business rule violation: admin authorization token is missing for guestId={}, roomId={}",
                    guestId,
                    roomId);
            return false;
        }

        try {
            Booking booking = bookingRepository.unBook(guestId, roomId);
            if (booking == null) {
                operationsErrorTotal.increment();
                applicationErrorsTotal.increment();
                LOGGER.warn(
                        "Business rule violation: active booking not found for guestId={}, roomId={}",
                        guestId,
                        roomId);
                return false;
            }
            operationsSuccessTotal.increment();
            LOGGER.info(
                    "Cancellation operation completed successfully: bookingId={}, guestId={}, roomId={}",
                    booking.Id,
                    guestId,
                    roomId);
            return true;
        } catch (RuntimeException e) {
            operationsErrorTotal.increment();
            applicationErrorsTotal.increment();
            LOGGER.error(
                    "Exception occurred during cancellation operation for guestId={}, roomId={}",
                    guestId,
                    roomId,
                    e);
            return false;
        }
    }
}