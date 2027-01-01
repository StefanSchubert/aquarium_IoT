package de.bluewhale.iot.rest;

import de.bluewhale.iot.adapter.SabiProjectAdapter;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SabiReportingController {

    private final SabiProjectAdapter sabi;

    public SabiReportingController(SabiProjectAdapter sabi) {
        this.sabi = sabi;
    }

    @PostMapping("/sabi/pause")
    public ResponseEntity<Void> pause(
            @RequestHeader(value = "Sabi-Api-Key", required = false) String apiKey,
            @RequestParam("hours") int hours) {
        if (hours < 0) return ResponseEntity.badRequest().build();
        if (!sabi.pauseReporting(apiKey, hours)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        return ResponseEntity.noContent().build();
    }
}
