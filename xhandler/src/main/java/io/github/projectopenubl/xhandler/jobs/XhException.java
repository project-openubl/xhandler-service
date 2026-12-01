package io.github.projectopenubl.xhandler.jobs;

/**
 * pulpcore's PulpException: a task failure with a stable error code, which the task's {@code error}
 * carries as {@code error_code} (other failures carry only a description). Codes follow pulp's
 * numbering where pulp has the same failure ({@code PLP0000} → {@code XH0000}, …).
 */
public class XhException extends RuntimeException {

    /** pulp's InternalErrorException. */
    public static final String INTERNAL_ERROR = "XH0000";
    /** pulp's DomainProtectedError: a domain still holds objects that keep it. */
    public static final String DOMAIN_PROTECTED = "XH0007";
    /** pulp's ExportError. */
    public static final String EXPORT_ERROR = "XH0015";
    /** pulp's ProtectedResourceError: an object other objects still reference. */
    public static final String PROTECTED_RESOURCE = "XH0029";

    private final String errorCode;

    public XhException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public String errorCode() {
        return errorCode;
    }
}
