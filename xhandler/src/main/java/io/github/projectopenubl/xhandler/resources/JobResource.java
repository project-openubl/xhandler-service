package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.models.utils.ModelToRepresentation;
import io.github.projectopenubl.xhandler.representations.idm.JobRepresentation;
import io.github.projectopenubl.xhandler.models.JobProvider;
import io.github.projectopenubl.xhandler.jobs.Jobs;
import io.github.projectopenubl.xhandler.models.JobModel;

import io.github.projectopenubl.xhandler.resources.exceptions.ApiException;
import io.github.projectopenubl.xhandler.representations.idm.PageRepresentation;
import io.github.projectopenubl.xhandler.security.Permission;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.QueryParam;
import java.util.List;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.Operation;

/** A domain's jobs, shaped like Pulp's tasks so xhandler-ui can reuse pulp-ui-2's patterns (§10.1). */
@Path("/{domain}/api/v1/jobs")
public class JobResource {

    private final ModelToRepresentation modelToRepresentation;

    private final JobProvider jobProvider;


    private final DomainAccess access;
    private final Jobs jobs;

    public JobResource(DomainAccess access, Jobs jobs, JobProvider jobProvider, ModelToRepresentation modelToRepresentation) {
        this.modelToRepresentation = modelToRepresentation;
        this.jobProvider = jobProvider;
        this.access = access;
        this.jobs = jobs;
    }

    @Operation(operationId = "listJobs")
    @GET
    @Transactional
    public PageRepresentation<JobRepresentation> list(
            @PathParam("domain") String domainName,
            @QueryParam("state") String state,
            @QueryParam("name") String name,
            @QueryParam("limit") Integer limit,
            @QueryParam("offset") Integer offset) {
        UUID domainId = access.idOf(domainName);
        access.enter(domainId, Permission.VIEW_JOB);
        int size = PageRepresentation.limit(limit);
        int from = PageRepresentation.offset(offset);
        List<JobModel> page = jobProvider.getJobs(state, name, from, size);
        return PageRepresentation.of(page.stream().map(modelToRepresentation::toRepresentation).toList(), jobProvider.countJobs(state, name), size, from);
    }

    @Operation(operationId = "getJob")
    @GET
    @Path("/{jobId}")
    @Transactional
    public JobRepresentation get(@PathParam("domain") String domainName, @PathParam("jobId") UUID jobId) {
        UUID domainId = access.idOf(domainName);
        access.enter(domainId, Permission.VIEW_JOB);
        JobModel job = jobProvider.getJob(jobId).orElse(null);
        if (job == null) {
            throw ApiException.notFound();
        }
        return modelToRepresentation.toRepresentation(job);
    }

    @Operation(operationId = "cancelJob")
    @POST
    @Path("/{jobId}/cancel")
    @Transactional
    public JobRepresentation cancel(@PathParam("domain") String domainName, @PathParam("jobId") UUID jobId) {
        UUID domainId = access.idOf(domainName);
        access.enter(domainId, Permission.CANCEL_JOB);
        JobModel job = jobProvider.getJob(jobId).orElse(null);
        if (job == null) {
            throw ApiException.notFound();
        }
        if (!"waiting".equals(job.getState()) && !"running".equals(job.getState())) {
            throw ApiException.conflict("job_finished", "El trabajo ya terminó.");
        }
        if ("document.attempt".equals(job.getName())) {
            // SUNAT attempts are controlled through the document (hold/release), never canceled
            throw ApiException.conflict("job_not_cancelable", "Los envíos a SUNAT se controlan desde el documento.");
        }
        jobs.cancel(jobId);
        jobProvider.refresh(job);
        return modelToRepresentation.toRepresentation(job);
    }

}
