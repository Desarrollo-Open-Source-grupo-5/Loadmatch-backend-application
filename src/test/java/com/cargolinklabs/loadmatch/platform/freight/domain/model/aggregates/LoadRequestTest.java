package com.cargolinklabs.loadmatch.platform.freight.domain.model.aggregates;

import com.cargolinklabs.loadmatch.platform.freight.domain.model.valueobjects.*;
import com.cargolinklabs.loadmatch.platform.shared.domain.model.valueobjects.Coordinates;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class LoadRequestTest {
    private final VehicleTypeId vehicle = new VehicleTypeId(UUID.randomUUID());
    private final Route route = new Route(
            new Location("Origen", "Lima", new Coordinates(-12.05, -77.04)),
            new Location("Destino", "Ate", new Coordinates(-12.03, -76.93)));
    private final Dimensions size = new Dimensions(1, 1, 1);
    private final Money rate = Money.ofSoles(BigDecimal.valueOf(300));
    private final LocalDateTime pickup = LocalDateTime.now(ZoneId.of("America/Lima")).plusMinutes(30);

    private LoadRequest published() {
        var load = new LoadRequest(new ShipperId(UUID.randomUUID()), vehicle, route, 1200, size, "Monitores", rate, pickup);
        load.publish();
        return load;
    }

    @Test
    void editsPublishedLoadWithoutChangingItsIdentityOrPublicationDate() {
        var load = published();
        var id = load.getId();
        var publishedAt = load.getPublishedAt();
        load.revise(vehicle, route, 800, size, "Monitores", rate, pickup);
        assertEquals(800, load.getWeightKg());
        assertEquals(id, load.getId());
        assertEquals(publishedAt, load.getPublishedAt());
        assertTrue(load.isAvailable());
    }

    @Test
    void requiresACancellationReasonAndKeepsCancelledLoadUnavailable() {
        var load = published();
        assertThrows(IllegalArgumentException.class, () -> load.cancel(" "));
        assertTrue(load.isAvailable());
        load.cancel("  Cambio de fecha  ");
        assertEquals("Cambio de fecha", load.getCancellationReason());
        assertFalse(load.isAvailable());
        assertThrows(IllegalStateException.class, load::markAsAssigned);
    }

    @Test
    void assignedLoadCannotBeEditedOrCancelled() {
        var load = published();
        load.markAsAssigned();
        assertThrows(IllegalStateException.class, () -> load.revise(vehicle, route, 800, size, "Monitores", rate, pickup));
        assertThrows(IllegalStateException.class, () -> load.cancel("Cambio de fecha"));
        assertEquals(1200, load.getWeightKg());
    }
}
