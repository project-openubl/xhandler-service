package io.github.projectopenubl.xhandler.models;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Email suppressions, sender domains and the delivery log (DESIGN.md §11.6, §26.5); every method
 * joins the caller's transaction, which entered the domain. Addresses are normalized (stripped,
 * lower case) here.
 */
public interface EmailProvider {

    record EmailSuppression(String address, String reason, Instant createdAt) {}

    record SenderDomain(UUID id, String domain, String verificationToken, Instant verifiedAt) {}

    /** Newest first. */
    List<EmailSuppression> getEmailSuppressions();

    /** Whether the address hard-bounced or complained. */
    boolean isEmailSuppressed(String address);

    /** False when the address wasn't suppressed. */
    boolean deleteEmailSuppression(String address);

    /** Inserts the suppression, or replaces its reason. */
    void suppressEmail(UUID domainId, String address, String reason);

    /** Adds the sender domain unless this domain already has it. */
    void addSenderDomain(UUID id, UUID domainId, String domain, String verificationToken);

    /** Ordered by sender domain. */
    List<SenderDomain> getSenderDomains();

    Optional<SenderDomain> getSenderDomain(String domain);

    void markSenderDomainVerified(String domain);

    boolean isSenderDomainVerified(String domain);

    void addEmailDelivery(UUID id, UUID domainId, UUID documentId, String recipient, String result, String detail);
}
