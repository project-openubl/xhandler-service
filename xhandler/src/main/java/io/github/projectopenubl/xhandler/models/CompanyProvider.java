package io.github.projectopenubl.xhandler.models;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/** Storage of {@link CompanyModel}s; every method joins the caller's transaction, which entered the domain. */
public interface CompanyProvider {

    /** Creates a company with {@code id}: {@code init} sets its fields before it is persisted. */
    /** A new, not yet persisted company with {@code id}; see {@link #persist}. */
    CompanyModel newCompany(UUID id);

    void persist(CompanyModel company);

    void delete(CompanyModel company);

    CompanyModel addCompany(UUID id, Consumer<CompanyModel> init);

    Optional<CompanyModel> getCompany(UUID id);

    /** Same as {@link #getCompany}, locking the row until the transaction ends. */
    Optional<CompanyModel> getCompanyForUpdate(UUID id);

    /** Same as {@link #getCompany}, share-locking the row until the transaction ends. */
    Optional<CompanyModel> getCompanyForShare(UUID id);

    /** Re-reads the company from the database (after native updates that bypass the session). */
    void refresh(CompanyModel company);

    /** Writes pending changes now, so constraint violations surface here. */
    void flush();

    /** Every company row the open domain can see, deleted ones included. */
    long countCompanies();

    /** Companies not deleted, oldest first. */
    List<CompanyModel> getCompanies(int offset, int limit);

    /**
     * A page of live companies matching pulp-style filters ({@code ruc}, {@code razon_social} lookups,
     * {@code sunat_env}, {@code active}, {@code xh_id__in}, {@code prn__in}, {@code q}) and ordering;
     * {@code only} limits them to those ids (queryset scoping), null for all.
     */
    List<CompanyModel> searchCompanies(io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query, java.util.Set<UUID> only, int offset,
            int limit);

    long countCompanies(io.github.projectopenubl.xhandler.models.jpa.filters.ListQuery query, java.util.Set<UUID> only);

    /** How many companies {@link #getCompanies} pages over. */
    long countLiveCompanies();

    /**
     * Whether the company is busy: a document waiting for SUNAT (pending_send, in_progress,
     * unknown, voiding) or a waiting or running job about one of its documents, reports or SIRE
     * periods. It can't be deleted meanwhile.
     */
    boolean isBusy(UUID companyId);

    /** Storage keys the company's rows reference ({@code company_file_refs}). */
    List<String> getFileRefs(UUID domainId, UUID companyId);

    /** Vault references of the company's private keys. */
    List<String> getKeyRefs(UUID domainId, UUID companyId);

    /** Deletes the deleted company's rows for good ({@code purge_company}); returns the counts as JSON text. */
    String purgeCompany(UUID domainId, UUID companyId);

    /** Failed RUC verifications of a RUC in the last hour, across domains. */
    int countRecentFailedVerifications(String ruc);

    /** Records a failed RUC verification (SUNAT refused the SOL user), across domains. */
    void recordFailedVerification(String ruc);

}
