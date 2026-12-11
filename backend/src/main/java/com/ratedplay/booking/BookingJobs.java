package com.ratedplay.booking;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class BookingJobs {

    private static final Logger log = LoggerFactory.getLogger(BookingJobs.class);

    private final BookingService bookings;

    public BookingJobs(BookingService bookings) {
        this.bookings = bookings;
    }

    @Scheduled(fixedDelayString = "${ratedplay.jobs.expire-holds-ms:15000}")
    public void expireHolds() {
        int released;
        do {
            released = bookings.expireHolds();
            if (released > 0) {
                log.info("Released {} expired payment holds", released);
            }
        } while (released > 0);
    }
}
