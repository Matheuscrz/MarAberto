package com.maraberto.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.maraberto.operations.application.GeoProximity;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class GeoProximityTests {

    private record Pin(String name, double lat, double lon) {}

    @Test
    void returnsAllWhenCoordinatesAreOmitted() {
        List<Pin> pins = List.of(
                new Pin("Atalaia", -10.985, -37.045),
                new Pin("Salvador", -13.005, -38.525));

        List<Pin> result = GeoProximity.filter(pins, null, null, null, Pin::lat, Pin::lon);

        assertThat(result).containsExactlyElementsOf(pins);
    }

    @Test
    void filtersToWithinThirtyKilometers() {
        Pin atalaia = new Pin("Atalaia", -10.985, -37.045);
        Pin barra = new Pin("Barra", -10.920, -37.030);
        Pin salvador = new Pin("Salvador", -13.005, -38.525);

        List<Pin> result = GeoProximity.filter(
                List.of(atalaia, barra, salvador),
                -10.980, -37.040, 30_000,
                Pin::lat, Pin::lon);

        assertThat(result).containsExactly(atalaia, barra);
    }

    @Test
    void rejectsPartialCoordinatesAndOutOfRangeRadius() {
        List<Pin> pins = List.of(new Pin("Atalaia", -10.985, -37.045));

        assertThatThrownBy(() -> GeoProximity.filter(
                pins, -10.98, null, 30_000, Pin::lat, Pin::lon))
                .isInstanceOf(ResponseStatusException.class);

        assertThatThrownBy(() -> GeoProximity.filter(
                pins, -10.98, -37.04, 50_000, Pin::lat, Pin::lon))
                .isInstanceOf(ResponseStatusException.class);
    }
}
