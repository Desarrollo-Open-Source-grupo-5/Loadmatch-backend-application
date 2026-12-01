package com.cargolinklabs.loadmatch.platform.freight.application.internal.commandservices;

import com.cargolinklabs.loadmatch.platform.freight.application.commandservices.LoadRequestCommandService;
import com.cargolinklabs.loadmatch.platform.freight.domain.model.aggregates.LoadRequest;
import com.cargolinklabs.loadmatch.platform.freight.domain.model.commands.ChangeLoadRequestStatusCommand;
import com.cargolinklabs.loadmatch.platform.freight.domain.model.commands.CreateLoadRequestCommand;
import com.cargolinklabs.loadmatch.platform.freight.domain.model.valueobjects.*;
import com.cargolinklabs.loadmatch.platform.freight.domain.repositories.LoadRequestRepository;
import com.cargolinklabs.loadmatch.platform.shared.application.result.ApplicationError;
import com.cargolinklabs.loadmatch.platform.shared.application.result.Result;
import com.cargolinklabs.loadmatch.platform.shared.domain.model.valueobjects.Coordinates;
import com.cargolinklabs.loadmatch.platform.iam.interfaces.acl.IamContextFacade;
import com.cargolinklabs.loadmatch.platform.profiles.interfaces.acl.ProfilesContextFacade;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Load request command service implementation
 */
@Service
public class LoadRequestCommandServiceImpl implements LoadRequestCommandService {
    private final LoadRequestRepository loadRequestRepository;

    private final IamContextFacade iam;
    private final ProfilesContextFacade profiles;

    public LoadRequestCommandServiceImpl(LoadRequestRepository loadRequestRepository, IamContextFacade iam,
                                         ProfilesContextFacade profiles) {
        this.iam = iam;
        this.profiles = profiles;
        this.loadRequestRepository = loadRequestRepository;
    }

    @Override
    public Result<LoadRequest, ApplicationError> handle(CreateLoadRequestCommand command) {
        var loadRequest = new LoadRequest(new ShipperId(command.shipperId()), new VehicleTypeId(command.vehicleTypeId()),
                routeFrom(command), command.weightKg(), dimensionsFrom(command), command.cargoType(),
                Money.ofSoles(command.offeredRateAmount()), command.pickupAt());
        loadRequest.publish();
        return Result.success(loadRequestRepository.save(loadRequest));
    }

    @Override
    @Transactional
    public Result<LoadRequest, ApplicationError> updatePublished(LoadRequestId id, CreateLoadRequestCommand details,
                                                                 LoadRequestStatus status, String reason, String actorEmail) {
        var stored = loadRequestRepository.findByIdForUpdate(id);
        if (stored.isEmpty()) {
            return Result.failure(ApplicationError.notFound("Load_Request", id.loadRequestId().toString()));
        }
        var load = stored.get();
        var owner = profiles.fetchUserIdByShipperId(load.getShipperId().shipperId());
        if (owner.isEmpty() || !owner.equals(iam.fetchUserIdByEmail(actorEmail))
                || !load.getShipperId().shipperId().equals(details.shipperId())) {
            return Result.failure(ApplicationError.forbidden("shipper-owner", "Only the publishing shipper can change this load"));
        }
        if (status == LoadRequestStatus.CANCELLED && load.getStatus() == status
                && reason != null && reason.trim().equals(load.getCancellationReason())) {
            return Result.success(load);
        }
        if (!load.isAvailable()) {
            return Result.failure(ApplicationError.conflict("Load_Request", "Only a published load can be edited or cancelled"));
        }
        if (status == LoadRequestStatus.CANCELLED) {
            load.cancel(reason);
        } else if (status == null || status == LoadRequestStatus.PUBLISHED) {
            load.revise(new VehicleTypeId(details.vehicleTypeId()), routeFrom(details), details.weightKg(),
                    dimensionsFrom(details), details.cargoType(), Money.ofSoles(details.offeredRateAmount()), details.pickupAt());
        } else {
            return Result.failure(ApplicationError.validationError("status", "Expected PUBLISHED or CANCELLED"));
        }
        return Result.success(loadRequestRepository.save(load));
    }

    private static Dimensions dimensionsFrom(CreateLoadRequestCommand command) {
        return new Dimensions(command.lengthM(), command.widthM(), command.heightM());
    }

    private static Route routeFrom(CreateLoadRequestCommand command) {
        return new Route(
                new Location(command.originAddress(), command.originDistrict(),
                        new Coordinates(command.originLatitude(), command.originLongitude())),
                new Location(command.destinationAddress(), command.destinationDistrict(),
                        new Coordinates(command.destinationLatitude(), command.destinationLongitude())));
    }

    @Override
    @Transactional
    public Result<LoadRequest, ApplicationError> handle(ChangeLoadRequestStatusCommand command) {
        var loadRequest = loadRequestRepository.findByIdForUpdate(command.loadRequestId());
        if (loadRequest.isEmpty()) {
            return Result.failure(ApplicationError.notFound(
                    "Load_Request", command.loadRequestId().loadRequestId().toString()));
        }
        var load = loadRequest.get();
        var target = command.targetStatus();
        if (load.getStatus() == target
                && (target == LoadRequestStatus.IN_TRANSIT || target == LoadRequestStatus.DELIVERED)) {
            return Result.success(load);
        }
        try {
            switch (target) {
                case ASSIGNED -> load.markAsAssigned();
                case IN_TRANSIT -> load.markInTransit();
                case DELIVERED -> {
                    // A delayed trip may deliver without a separate pickup or in-transit update.
                    if (load.getStatus() == LoadRequestStatus.ASSIGNED) {
                        load.markInTransit();
                    }
                    load.markAsDelivered();
                }
                default -> {
                    return Result.failure(ApplicationError.validationError(
                            "targetStatus", "Status %s cannot be set from another context".formatted(target)));
                }
            }
        } catch (IllegalStateException e) {
            return Result.failure(ApplicationError.businessRuleViolation("load-request-status", e.getMessage()));
        }
        return Result.success(loadRequestRepository.save(load));
    }
}
