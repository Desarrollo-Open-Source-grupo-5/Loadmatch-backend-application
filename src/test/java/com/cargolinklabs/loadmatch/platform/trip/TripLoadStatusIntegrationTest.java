package com.cargolinklabs.loadmatch.platform.trip;

import com.cargolinklabs.loadmatch.platform.freight.domain.model.aggregates.LoadRequest;
import com.cargolinklabs.loadmatch.platform.freight.domain.model.valueobjects.Dimensions;
import com.cargolinklabs.loadmatch.platform.freight.domain.model.valueobjects.LoadRequestStatus;
import com.cargolinklabs.loadmatch.platform.freight.domain.model.valueobjects.Location;
import com.cargolinklabs.loadmatch.platform.freight.domain.model.valueobjects.Money;
import com.cargolinklabs.loadmatch.platform.freight.domain.model.valueobjects.Route;
import com.cargolinklabs.loadmatch.platform.freight.domain.model.valueobjects.VehicleTypeId;
import com.cargolinklabs.loadmatch.platform.freight.domain.repositories.LoadRequestRepository;
import com.cargolinklabs.loadmatch.platform.freight.infrastructure.persistence.LoadStatusReconciliation;
import com.cargolinklabs.loadmatch.platform.shared.domain.model.valueobjects.Coordinates;
import com.cargolinklabs.loadmatch.platform.trip.application.commandservices.TripCommandService;
import com.cargolinklabs.loadmatch.platform.trip.domain.model.aggregates.Trip;
import com.cargolinklabs.loadmatch.platform.trip.domain.model.commands.ConfirmDeliveryCommand;
import com.cargolinklabs.loadmatch.platform.trip.domain.model.commands.UpdateTripStatusCommand;
import com.cargolinklabs.loadmatch.platform.trip.domain.model.valueobjects.CarrierId;
import com.cargolinklabs.loadmatch.platform.trip.domain.model.valueobjects.LoadRequestId;
import com.cargolinklabs.loadmatch.platform.trip.domain.model.valueobjects.ShipperId;
import com.cargolinklabs.loadmatch.platform.trip.domain.model.valueobjects.TripStatus;
import com.cargolinklabs.loadmatch.platform.trip.domain.model.valueobjects.VehicleId;
import com.cargolinklabs.loadmatch.platform.trip.domain.repositories.TripRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static com.cargolinklabs.loadmatch.platform.trip.domain.model.valueobjects.TripStatus.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class TripLoadStatusIntegrationTest {
    @Autowired TripCommandService commands;
    @Autowired TripRepository trips;
    @Autowired LoadRequestRepository loads;
    @Autowired LoadStatusReconciliation reconciliation;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager entities;
    private LoadRequest load;
    private Trip trip;

    @BeforeEach
    void assignLoad() {
        var shipper = UUID.randomUUID();
        var route = new Route(new Location("Origen", "Lima", new Coordinates(-12.05, -77.04)),
                new Location("Destino", "Ate", new Coordinates(-12.03, -76.93)));
        var freightShipper = new com.cargolinklabs.loadmatch.platform.freight.domain.model.valueobjects.ShipperId(shipper);
        load = new LoadRequest(freightShipper, new VehicleTypeId(UUID.randomUUID()), route, 800,
                new Dimensions(1, 1, 1), "Escritorios", Money.ofSoles(BigDecimal.TEN), LocalDateTime.now().plusDays(2));
        load.publish();
        load.markAsAssigned();
        loads.save(load);
        trip = trips.save(new Trip(new LoadRequestId(load.getId().loadRequestId()), new ShipperId(shipper),
                new CarrierId(UUID.randomUUID()), new VehicleId(UUID.randomUUID())));
        advance(EN_ROUTE_TO_PICKUP);
    }

    static Stream<List<TripStatus>> routesToDelivery() {
        return Stream.of(List.of(AT_PICKUP_POINT, CARGO_PICKED_UP, IN_TRANSIT),
                List.of(DELAYED, IN_TRANSIT), List.of(DELAYED),
                List.of(DELAYED, EN_ROUTE_TO_PICKUP, AT_PICKUP_POINT, CARGO_PICKED_UP, IN_TRANSIT));
    }

    @ParameterizedTest
    @MethodSource("routesToDelivery")
    void completionIsVisibleInBothShipperViews(List<TripStatus> route) {
        for (var status : route) {
            advance(status);
            if (status == CARGO_PICKED_UP || status == IN_TRANSIT) {
                assertLoadStatus(LoadRequestStatus.IN_TRANSIT);
            }
        }
        advance(DELIVERED);
        assertLoadStatus(LoadRequestStatus.DELIVERED);
        assertTrue(commands.handle(new ConfirmDeliveryCommand(trip.getId())).isSuccess());
        assertLoadStatus(LoadRequestStatus.DELIVERED);
        assertEquals(COMPLETED, trips.findById(trip.getId()).orElseThrow().getStatus());
    }

    @Test
    void repairUsesTripHistoryAndPreservesTheStateOfAlreadySynchronizedLoads() {
        advance(DELAYED);
        reconciliation.run(null);
        assertLoadStatus(LoadRequestStatus.ASSIGNED);
        advance(IN_TRANSIT);
        advance(DELAYED);
        overwriteLoadStatus("ASSIGNED");
        reconciliation.run(null);
        assertLoadStatus(LoadRequestStatus.IN_TRANSIT);
        advance(DELIVERED);
        assertTrue(commands.handle(new ConfirmDeliveryCommand(trip.getId())).isSuccess());
        overwriteLoadStatus("ASSIGNED");
        reconciliation.run(null);
        assertLoadStatus(LoadRequestStatus.DELIVERED);
        reconciliation.run(null);
        assertLoadStatus(LoadRequestStatus.DELIVERED);
    }

    @Test
    void rejectedFreightTransitionDoesNotAdvanceTripOrAppendHistory() {
        advance(DELAYED);
        overwriteLoadStatus("CANCELLED");
        var before = trips.findById(trip.getId()).orElseThrow().getHistory().size();
        assertTrue(commands.handle(new UpdateTripStatusCommand(trip.getId(), DELIVERED, null, "/evidence")).isFailure());
        reconciliation.run(null);
        assertLoadStatus(LoadRequestStatus.CANCELLED);
        var stored = trips.findById(trip.getId()).orElseThrow();
        assertEquals(DELAYED, stored.getStatus());
        assertEquals(before, stored.getHistory().size());
    }

    private void advance(TripStatus status) {
        var result = commands.handle(new UpdateTripStatusCommand(trip.getId(), status, null,
                status == DELIVERED ? "/evidence" : null));
        assertTrue(result.isSuccess(), result::toString);
        entities.flush();
        entities.clear();
    }

    private void overwriteLoadStatus(String status) {
        entities.flush();
        entities.clear();
        jdbc.update("UPDATE freight.load_requests SET status = ? WHERE id = ?", status, load.getId().loadRequestId());
    }

    private void assertLoadStatus(LoadRequestStatus expected) {
        entities.flush();
        entities.clear();
        assertEquals(expected, loads.findById(load.getId()).orElseThrow().getStatus());
        assertEquals(expected, loads.findByShipperId(load.getShipperId()).getFirst().getStatus());
    }
}
