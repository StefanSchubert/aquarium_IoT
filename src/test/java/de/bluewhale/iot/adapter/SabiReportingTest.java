package de.bluewhale.iot.adapter;

import de.bluewhale.iot.rest.MeasurementController;
import de.bluewhale.iot.rest.SabiReportingController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SabiReportingTest {
    private static final Instant START = Instant.parse("2026-01-01T10:00:00Z");
    private final Clock clock = mock(Clock.class);
    private final DS18B20_Device sensor = mock(DS18B20_Device.class);
    private final RestTemplate client = new RestTemplate();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(client).build();
    private final SabiProjectAdapter sabi = new SabiProjectAdapter(clock, client);
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        when(clock.instant()).thenReturn(START);
        sabi.temperatureSensor = sensor;
        sabi.objectMapper = new ObjectMapper();
        sabi.activatesSabiSupport = true;
        sabi.sabiTemperatureApiKey = "test-key";
        sabi.sabiTemperatureRestEndpointURI = "https://example.invalid/temp";
        MeasurementController local = new MeasurementController();
        ReflectionTestUtils.setField(local, "ds18B20Device", sensor);
        mvc = MockMvcBuilders.standaloneSetup(local, new SabiReportingController(sabi)).build();
    }

    private void pause(int hours) throws Exception {
        mvc.perform(post("/sabi/pause").header("Sabi-Api-Key", "test-key")
                .param("hours", Integer.toString(hours))).andExpect(status().isNoContent());
    }

    private void expectFreshReport() {
        when(sensor.getConreateTemperatueValueInCelsius()).thenReturn(24.5);
        server.expect(requestTo(sabi.sabiTemperatureRestEndpointURI))
                .andExpect(content().json("{\"measuredValueInCelsius\":24.5}"))
                .andRespond(withSuccess());
    }

    @Test
    void skipsPausedTicksButKeepsLocalReadingsAndReportsOnceAtDeadline() throws Exception {
        pause(2);
        sabi.reportTemperature();
        when(clock.instant()).thenReturn(START.plusSeconds(7199));
        sabi.reportTemperature();
        verifyNoInteractions(sensor);

        when(sensor.getTemperatureMeasurementInPrometheusStyle()).thenReturn("sample");
        mvc.perform(get("/sensor/temp/ds18b20")).andExpect(status().isOk());
        verify(sensor).getTemperatureMeasurementInPrometheusStyle();

        when(clock.instant()).thenReturn(START.plusSeconds(7200));
        expectFreshReport();
        sabi.reportTemperature();
        server.verify();
        verify(sensor).getConreateTemperatueValueInCelsius();
    }

    @Test
    void expiryBetweenTicksDoesNotTriggerACatchUpReport() throws Exception {
        // Two-hour ticks at 12:00 and 14:00. The pause covers 11:30 to 12:30.
        when(clock.instant()).thenReturn(START.plusSeconds(5400));
        pause(1);
        when(clock.instant()).thenReturn(START.plusSeconds(7200));
        mvc.perform(post("/sabi/pause").header("Sabi-Api-Key", "wrong")
                .param("hours", "0")).andExpect(status().isForbidden());
        sabi.reportTemperature();
        verifyNoInteractions(sensor);

        when(clock.instant()).thenReturn(START.plusSeconds(14400));
        expectFreshReport();
        sabi.reportTemperature();
        server.verify();
        verify(sensor).getConreateTemperatueValueInCelsius();
    }

    @Test
    void rejectsUnconfiguredKeys() throws Exception {
        for (String key : new String[]{"", "<YOUR API KEY>"}) {
            sabi.sabiTemperatureApiKey = key;
            mvc.perform(post("/sabi/pause").header("Sabi-Api-Key", key)
                    .param("hours", "1")).andExpect(status().isForbidden());
        }
    }

    @Test
    void zeroClearsThePauseWithoutSendingAnExtraSample() throws Exception {
        pause(2);
        pause(0);
        verifyNoInteractions(sensor);
        expectFreshReport();
        sabi.reportTemperature();
        server.verify();
    }

    @Test
    void rejectsMissingOrIncorrectKeysAndInvalidDurationsWithoutChangingTheSchedule() throws Exception {
        mvc.perform(post("/sabi/pause").param("hours", "1")).andExpect(status().isForbidden());
        mvc.perform(post("/sabi/pause").header("Sabi-Api-Key", "wrong")
                .param("hours", "1")).andExpect(status().isForbidden());
        for (String hours : new String[]{"-1", "0.5", "abc"}) {
            mvc.perform(post("/sabi/pause").header("Sabi-Api-Key", "test-key")
                    .param("hours", hours)).andExpect(status().isBadRequest());
        }
        expectFreshReport();
        sabi.reportTemperature();
        server.verify();
    }

    @Test
    void cannotEnablePermanentlyDisabledReporting() throws Exception {
        sabi.activatesSabiSupport = false;
        mvc.perform(post("/sabi/pause").header("Sabi-Api-Key", "test-key")
                .param("hours", "0")).andExpect(status().isForbidden());
        sabi.reportTemperature();
        verifyNoInteractions(sensor);
    }
}
