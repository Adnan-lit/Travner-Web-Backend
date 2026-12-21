package org.adnan.travner;

import java.time.ZoneOffset;
import java.util.TimeZone;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class TravnerApplication {

    public static void main(String[] args) {
        // Timestamps are LocalDateTime and go out without a zone; the web app reads them as UTC,
        // so the clock must be UTC wherever the server runs, not the host's zone.
        TimeZone.setDefault(TimeZone.getTimeZone(ZoneOffset.UTC));
        SpringApplication.run(TravnerApplication.class, args);
    }

}
