package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.managers.KeyRotationManager;
import io.github.projectopenubl.xhandler.models.JobQueueProvider;
import io.github.projectopenubl.xhandler.models.MaintenanceProvider;
import io.github.projectopenubl.xhandler.models.PlatformProvider;
import io.github.projectopenubl.xhandler.representations.idm.CountRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.MigrationRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.admin.KeyRotationRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.admin.PartitionsRepairedRepresentation;
import io.github.projectopenubl.xhandler.security.PlatformAdmin;
import io.github.projectopenubl.xhandler.utils.Deadlines;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import java.time.LocalDate;
import java.util.List;
import org.eclipse.microprofile.openapi.annotations.Operation;

/**
 * Platform maintenance (DESIGN.md §15; docs/runbooks), as pulpcore's {@code repair/}: key rotation,
 * the database migrations, missing partitions and stuck documents. Platform-wide (call it under
 * the default domain) and superuser-only: no access policy, so pulpcore's fallback applies.
 */
@Path("/{domain}/api/v1")
public class MaintenanceResource {

    private final KeyRotationManager rotation;
    private final PlatformProvider platform;
    private final MaintenanceProvider maintenanceProvider;
    private final JobQueueProvider jobQueueProvider;
    private final PlatformAdmin admin;

    public MaintenanceResource(KeyRotationManager rotation, PlatformProvider platform, MaintenanceProvider maintenanceProvider,
            JobQueueProvider jobQueueProvider, PlatformAdmin admin) {
        this.rotation = rotation;
        this.platform = platform;
        this.maintenanceProvider = maintenanceProvider;
        this.jobQueueProvider = jobQueueProvider;
        this.admin = admin;
    }

    @Operation(operationId = "rotateKeys", summary = "Re-cifra todos los secretos y llaves con la llave maestra actual")
    @POST
    @Path("/keys/rotate")
    public KeyRotationRepresentation rotateKeys() {
        admin.require();
        KeyRotationManager.Result result = rotation.rewrapAll();
        return new KeyRotationRepresentation(result.domains(), result.credentials(), result.signingKeys());
    }

    @Operation(operationId = "listMigrations", summary = "Migraciones de la base de datos aplicadas")
    @GET
    @Path("/migrations")
    @Transactional
    public List<MigrationRepresentation> migrations() {
        admin.require();
        return platform.getMigrations().stream()
                .map(m -> new MigrationRepresentation(m.version(), m.description(), m.success() ? "Success" : "Failed", m.installedOn())).toList();
    }

    /** Creates missing partitions now (normally a daily schedule). */
    @Operation(operationId = "repairPartitions", summary = "Crea ahora las particiones que falten")
    @POST
    @Path("/repair/partitions")
    @Transactional
    public PartitionsRepairedRepresentation repairPartitions() {
        admin.require();
        LocalDate today = Deadlines.todayInLima();
        maintenanceProvider.ensurePartitions(today);
        return new PartitionsRepairedRepresentation(today.toString());
    }

    /** Makes due again any non-definitive document no automatic attempt would pick up. */
    @Operation(operationId = "requeueStuckDocuments", summary = "Vuelve a programar los documentos atascados")
    @POST
    @Path("/repair/requeue-stuck")
    @Transactional
    public CountRepresentation requeueStuck() {
        admin.require();
        int n = platform.requeueStuckDocuments();
        jobQueueProvider.notifyReconcile();
        return new CountRepresentation(n);
    }
}
