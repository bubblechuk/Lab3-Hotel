package hotel;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class BookingService {

    private static final Logger LOGGER = LoggerFactory.getLogger(BookingService.class);

    private final IBookingRepository bookingRepository;
    private final ApplicationConfig config;
    private final Map<Integer, Integer> activeBookingsByGuest = new HashMap<>();

    private final Counter operationsTotal;
    private final Counter operationsSuccessTotal;
    private final Counter operationsErrorTotal;
    private final Counter bookingsTotal;
    private final Counter bookingsSuccessTotal;
    private final Counter bookingsOccupiedTotal;
    private final Counter bookingsErrorTotal;

    public BookingService(IBookingRepository bookingRepository) {
        this(bookingRepository, new SimpleMeterRegistry(), new ApplicationConfig());
    }

    public BookingService(IBookingRepository bookingRepository, MeterRegistry meterRegistry) {
        this(bookingRepository, meterRegistry, new ApplicationConfig());
    }

    public BookingService(
            IBookingRepository bookingRepository,
            MeterRegistry meterRegistry,
            ApplicationConfig config) {
        this.bookingRepository = bookingRepository;
        this.config = config;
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
    }

    public boolean book(Integer guestId, Integer roomId, Date startDate, Date endDate) {
        operationsTotal.increment();
        bookingsTotal.increment();
        LOGGER.info("Booking request received for guestId={} and roomId={} (from {} to {})",
                guestId, roomId, startDate, endDate);

        if (guestId == null || startDate == null || endDate == null || startDate.after(endDate)) {
            operationsErrorTotal.increment();
            bookingsErrorTotal.increment();
            LOGGER.warn("Invalid parameters for booking: guestId={}, roomId={}, start={}, end={}",
                    guestId, roomId, startDate, endDate);
            return false;
        }

        int currentActive = activeBookingsByGuest.getOrDefault(guestId, 0);
        if (currentActive >= config.getMaxActiveBookingsPerGuest()) {
            operationsErrorTotal.increment();
            bookingsErrorTotal.increment();
            LOGGER.warn(
                    "Booking limit reached for guestId={}: active={}, maxAllowed={} (env={})",
                    guestId,
                    currentActive,
                    config.getMaxActiveBookingsPerGuest(),
                    config.getEnvironment());
            return false;
        }

        try {
            boolean success = bookingRepository.book(guestId, roomId, startDate, endDate);
            if (!success) {
                operationsErrorTotal.increment();
                bookingsOccupiedTotal.increment();
                LOGGER.warn("Room {} is already booked or unavailable for guest {}", roomId, guestId);
                return false;
            }
            activeBookingsByGuest.put(guestId, currentActive + 1);
            operationsSuccessTotal.increment();
            bookingsSuccessTotal.increment();
            LOGGER.info("Room {} successfully booked for guest {}", roomId, guestId);
            return true;
        } catch (Exception e) {
            operationsErrorTotal.increment();
            bookingsErrorTotal.increment();
            LOGGER.error("Booking operation failed unexpectedly for guestId={} and roomId={}",
                    guestId, roomId, e);
            return false;
        }
    }

    public boolean unBook(Integer guestId, Integer roomId) {
        operationsTotal.increment();
        LOGGER.info("Cancellation request received for guestId={} and roomId={}", guestId, roomId);

        if (!config.isAllowCancellation()) {
            operationsErrorTotal.increment();
            LOGGER.warn(
                    "Cancellation is disabled in environment '{}' (guestId={}, roomId={})",
                    config.getEnvironment(),
                    guestId,
                    roomId);
            return false;
        }

        if (config.getAdminToken() == null || config.getAdminToken().isEmpty()) {
            operationsErrorTotal.increment();
            LOGGER.warn("Cancellation rejected: admin token is missing (guestId={}, roomId={})",
                    guestId, roomId);
            return false;
        }
        LOGGER.info("Cancellation authorized via configured admin token");

        try {
            Booking booking = bookingRepository.unBook(guestId, roomId);
            if (booking == null) {
                operationsErrorTotal.increment();
                LOGGER.warn(
                        "Cancellation rejected: active booking not found for guestId={} and roomId={}",
                        guestId,
                        roomId);
                return false;
            }
            int currentActive = activeBookingsByGuest.getOrDefault(guestId, 0);
            if (currentActive > 0) {
                activeBookingsByGuest.put(guestId, currentActive - 1);
            }
            operationsSuccessTotal.increment();
            LOGGER.info("Booking {} successfully canceled for guest {}", booking.Id, guestId);
            return true;
        } catch (Exception e) {
            operationsErrorTotal.increment();
            LOGGER.error("Cancellation operation failed for guestId={} and roomId={}",
                    guestId, roomId, e);
            return false;
        }
    }
}