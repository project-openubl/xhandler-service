package io.github.projectopenubl.xhandler.resources;

import io.github.projectopenubl.xhandler.models.SeriesProvider;
import io.github.projectopenubl.xhandler.models.CompanyProvider;
import io.github.projectopenubl.xhandler.models.DefaultSeries;
import io.github.projectopenubl.xhandler.models.CompanyModel;
import io.github.projectopenubl.xhandler.models.SeriesModel;

import io.github.projectopenubl.xhandler.Api;
import io.github.projectopenubl.xhandler.utils.Ids;
import io.github.projectopenubl.xhandler.security.DomainAccess;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import java.time.Instant;
import java.util.UUID;

/** Verified companies for tests, created on every run against a database that outlives the run. */
@ApplicationScoped
public class TestCompanies {

    private final SeriesProvider seriesProvider;

    private final CompanyProvider companyProvider;

    private final DomainAccess access;

    public TestCompanies(DomainAccess access, CompanyProvider companyProvider, SeriesProvider seriesProvider) {
        this.seriesProvider = seriesProvider;
        this.companyProvider = companyProvider;
        this.access = access;
    }

    public UUID verified(UUID domainId, String sunatEnv) {
        return verified(domainId, sunatEnv, Api.randomRuc());
    }

    public UUID verified(UUID domainId, String sunatEnv, String ruc) {
        return QuarkusTransaction.requiringNew().call(() -> {
            access.enterAsPlatform(domainId);
            CompanyModel company = companyProvider.newCompany(Ids.newId());
            company.setDomainId(domainId);
            company.setRuc(ruc);
            company.setRazonSocial("Empresa " + company.getRuc());
            company.setSunatEnv(sunatEnv);
            company.setRucVerifiedAt(Instant.now());
            companyProvider.persist(company);
            for (DefaultSeries.Entry entry : DefaultSeries.ENTRIES) {
                SeriesModel series = seriesProvider.newSeries(Ids.newId());
                series.setDomainId(domainId);
                series.setCompanyId(company.getId());
                series.setSunatEnv(sunatEnv);
                series.setTipoComprobante(entry.tipoComprobante());
                series.setSerie(entry.serie());
                series.setDefault(true);
                seriesProvider.persist(series);
            }
            return company.getId();
        });
    }
}
