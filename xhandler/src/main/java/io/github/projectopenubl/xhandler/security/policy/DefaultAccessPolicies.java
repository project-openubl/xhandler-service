package io.github.projectopenubl.xhandler.security.policy;

import io.github.projectopenubl.xhandler.resources.*;
import io.github.projectopenubl.xhandler.security.Permission.Model;
import io.github.projectopenubl.xhandler.security.policy.AccessPolicy.CreationHook;
import io.github.projectopenubl.xhandler.security.policy.AccessPolicy.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Each viewset's {@code DEFAULT_ACCESS_POLICY}, as pulpcore declares it on its viewsets: the resource
 * class it guards, the model of its objects and the path parameter naming one (for {@code has_obj_perms}
 * conditions), and its statements by action (the resource method's name). {@link AccessPolicyStore}
 * syncs them into {@code access_policy} at startup unless an administrator customized one.
 */
public final class DefaultAccessPolicies {

    /** Where a viewset's policy applies: its resource class, object model and object path parameter. */
    public record Binding(String viewset, Class<?> resource, Model model, String objectParam) {}

    private static final Map<String, AccessPolicy> POLICIES = new LinkedHashMap<>();
    private static final Map<Class<?>, Binding> BINDINGS = new LinkedHashMap<>();

    private DefaultAccessPolicies() {}

    public static Map<String, AccessPolicy> policies() {
        return POLICIES;
    }

    public static Binding binding(Class<?> resource) {
        return BINDINGS.get(resource);
    }

    /** Builds one viewset's policy. */
    static final class Builder {
        private final String viewset;
        private final List<Statement> statements = new ArrayList<>();
        private final List<CreationHook> hooks = new ArrayList<>();
        private Map<String, String> scoping;

        private Builder(String viewset) {
            this.viewset = viewset;
        }

        Builder allow(List<String> actions, String... conditions) {
            statements.add(new Statement(actions, List.of("authenticated"), "allow", List.of(conditions)));
            save();
            return this;
        }

        Builder allowAnyone(List<String> actions) {
            statements.add(new Statement(actions, List.of("*"), "allow", List.of()));
            save();
            return this;
        }

        Builder admin(List<String> actions) {
            statements.add(new Statement(actions, List.of("admin"), "allow", List.of()));
            save();
            return this;
        }

        Builder scoped() {
            scoping = Map.of("function", "scope_queryset");
            save();
            return this;
        }

        Builder creationHook(String function, List<String> roles) {
            hooks.add(new CreationHook(function, Map.of("roles", roles)));
            save();
            return this;
        }

        private void save() {
            POLICIES.put(viewset, new AccessPolicy(List.copyOf(statements), List.copyOf(hooks), scoping));
        }
    }

    static Builder policy(String viewset, Class<?> resource, Model model, String objectParam) {
        BINDINGS.put(resource, new Binding(viewset, resource, model, objectParam));
        Builder builder = new Builder(viewset);
        builder.save();
        return builder;
    }

    static {
        // pulpcore's DomainViewSet (viewsets/domain.py); "myPermissions" is the caller's permissions in
        // the domain; "migrate" acts on the request's domain
        policy("domains", DomainResource.class, Model.DOMAIN, "pk")
                .allow(List.of("list", "get", "myPermissions", "requestDomainPermissions"))
                .allow(List.of("create"), "has_model_perms:xhandler.add_domain")
                .allow(List.of("update", "partialUpdate", "migrate", "setLabel", "unsetLabel"), "has_model_or_obj_perms:xhandler.change_domain")
                .allow(List.of("delete"), "has_model_or_obj_perms:xhandler.delete_domain")
                .allow(List.of("listObjectRoles", "addObjectRole", "removeObjectRole"), "has_model_or_obj_perms:xhandler.manage_roles_domain")
                .scoped()
                .creationHook("add_roles_for_object_creator", List.of("xhandler.domain_owner"));
        // pulpcore's TaskViewSet (viewsets/task.py); purge is limited to deletable tasks by the queryset
        policy("tasks", TaskResource.class, Model.TASK, "taskId")
                .allow(List.of("list", "get", "purge"))
                .allow(List.of("delete"), "has_model_or_domain_or_obj_perms:xhandler.delete_task")
                .allow(List.of("cancel"), "has_model_or_domain_or_obj_perms:xhandler.change_task")
                .allow(List.of("myPermissions"))
                .allow(List.of("listObjectRoles", "addObjectRole", "removeObjectRole"), "has_model_or_domain_or_obj_perms:xhandler.manage_roles_task")
                .scoped()
                .creationHook("add_roles_for_object_creator", List.of("xhandler.task_owner"));
        // pulpcore's GroupViewSet and GroupUserViewSet (viewsets/user.py); group role assignments are
        // pulp's GroupRoleViewSet, superuser-only
        policy("groups", GroupResource.class, Model.GROUP, "groupId")
                .allow(List.of("list", "get"))
                .allow(List.of("create"), "has_model_perms:xhandler.add_group")
                .allow(List.of("update", "replace"), "has_model_or_obj_perms:xhandler.change_group")
                .allow(List.of("delete"), "has_model_or_obj_perms:xhandler.delete_group")
                .allow(List.of("listUsers"), "has_model_or_obj_perms:xhandler.view_group")
                .allow(List.of("addUser", "removeUser"), "has_model_or_obj_perms:xhandler.change_group")
                .allow(List.of("myPermissions"))
                .allow(List.of("listObjectRoles", "addObjectRole", "removeObjectRole"), "has_model_or_obj_perms:xhandler.manage_roles_group")
                .admin(List.of("listRoles", "getRole", "addRole", "removeRole"))
                .scoped()
                .creationHook("add_roles_for_object_creator", List.of("xhandler.group_owner"));
        // pulpcore's UserViewSet, RoleViewSet and UserRoleViewSet declare no policy: superuser only
        policy("users", UserResource.class, Model.USER, "userId").admin(List.of("*"));
        // pulpcore's AccessPolicyViewSet declares no policy: superuser-only
        policy("access_policies", io.github.projectopenubl.xhandler.resources.AccessPolicyResource.class, null, "policyId")
                .admin(List.of("*"));
        policy("roles", RoleResource.class, Model.ROLE, "roleId").admin(List.of("*"));
        // Who the caller is, the permission catalog and exchange rates: any signed-in caller
        policy("me", MeResource.class, null, null).allow(List.of("*"));
        policy("permissions", PermissionResource.class, null, null).allow(List.of("*"));
        policy("exchange-rates", ExchangeRateResource.class, null, null).allow(List.of("*"));

        policy("adapters", AdapterResource.class, Model.COMPANY, "companyId")
                .allow(List.of("uploadUbl", "sfs"), "has_model_or_domain_perms:xhandler.emit_document")
                .allow(List.of("createToken", "revokeToken", "listTokens"), "has_model_or_domain_or_obj_perms:xhandler.manage_adapter_token");
        policy("catalogs", CatalogResource.class, Model.COMPANY, "companyId")
                .allow(List.of("list", "get"), "has_model_or_domain_perms:xhandler.view_catalog")
                .allow(List.of("create", "update", "delete"), "has_model_or_domain_perms:xhandler.change_catalog");
        policy("certificates", CertificateResource.class, Model.COMPANY, "companyId")
                .allow(List.of("upload"), "has_model_or_domain_or_obj_perms:xhandler.change_certificate")
                .allow(List.of("get"), "has_model_or_domain_or_obj_perms:xhandler.view_company");
        policy("company-settings", CompanyEnvironmentResource.class, Model.COMPANY, "companyId")
                .allow(List.of("settings", "logo", "environment", "verify"), "has_model_or_domain_or_obj_perms:xhandler.change_company");
        policy("companies", CompanyResource.class, Model.COMPANY, "companyId")
                .allow(List.of("create"), "has_model_or_domain_perms:xhandler.add_company")
                .allow(List.of("list"))
                .allow(List.of("get", "series"), "has_model_or_domain_or_obj_perms:xhandler.view_company")
                .allow(List.of("delete"), "has_model_or_domain_or_obj_perms:xhandler.delete_company")
                .allow(List.of("deactivate", "activate", "createSeries", "updateSeries"), "has_model_or_domain_or_obj_perms:xhandler.change_company")
                .scoped()
                .creationHook("add_roles_for_object_creator", List.of("xhandler.company_owner"));
        policy("conformity", ConformityResource.class, Model.DOCUMENT, "documentId")
                .allow(List.of("document"), "has_model_or_domain_or_obj_perms:xhandler.view_document")
                .allow(List.of("list", "export"), "has_model_or_domain_perms:xhandler.view_document");
        policy("credentials", CredentialResource.class, Model.COMPANY, "companyId")
                .allow(List.of("list"), "has_model_or_domain_or_obj_perms:xhandler.view_company")
                .allow(List.of("putSol", "putGre", "putSire", "putSmtp", "putLookup"), "has_model_or_domain_or_obj_perms:xhandler.change_credential");
        policy("document-emails", DocumentEmailResource.class, Model.DOCUMENT, "documentId")
                .allow(List.of("send"), "has_model_or_domain_or_obj_perms:xhandler.share_document");
        policy("documents", DocumentResource.class, Model.DOCUMENT, "documentId")
                .allow(List.of("create"), "has_model_or_domain_perms:xhandler.emit_document")
                .allow(List.of("list"), "has_model_or_domain_perms:xhandler.view_document")
                .allow(List.of("get", "events", "file"), "has_model_or_domain_or_obj_perms:xhandler.view_document")
                .allow(List.of("retry", "hold", "release", "delivered"), "has_model_or_domain_or_obj_perms:xhandler.handle_document")
                .allow(List.of("voidDocument", "cancelVoid"), "has_model_or_domain_or_obj_perms:xhandler.void_document")
                .allow(List.of("accessLink", "revokeAccessLinks"), "has_model_or_domain_or_obj_perms:xhandler.share_document")
                .admin(List.of("bulkRetry"));
        // pulpcore's exporters declare no access policy: superuser only
        policy("drafts", DraftResource.class, Model.DRAFT, "draftId")
                .allow(List.of("create"), "has_model_or_domain_perms:xhandler.change_draft")
                .allow(List.of("list"), "has_model_or_domain_perms:xhandler.view_draft")
                .allow(List.of("get"), "has_model_or_domain_or_obj_perms:xhandler.view_draft")
                .allow(List.of("update", "delete"), "has_model_or_domain_or_obj_perms:xhandler.change_draft")
                .allow(List.of("issue"), "has_model_or_domain_perms:xhandler.emit_document");
        policy("email-suppressions", EmailSuppressions.class, Model.EMAIL_SUPPRESSION, null)
                .allow(List.of("list"), "has_model_or_domain_perms:xhandler.view_emailsuppression")
                .allow(List.of("remove"), "has_model_or_domain_perms:xhandler.change_emailsuppression")
                .admin(List.of("create"));
        policy("identity-lookups", IdentityLookup.class, Model.COMPANY, "companyId")
                .allow(List.of("lookup"), "has_model_or_domain_or_obj_perms:xhandler.lookup_identity");
        policy("notifications", NotificationResource.class, Model.NOTIFICATION, null)
                .allow(List.of("list", "read", "readAll", "preferences", "getSettings"), "has_model_or_domain_perms:xhandler.view_notification")
                .allow(List.of("setPreferences", "settings"), "has_model_or_domain_perms:xhandler.change_notification");
        policy("pse", PseResource.class, Model.COMPANY, "companyId")
                .allow(List.of("list"), "has_model_or_domain_or_obj_perms:xhandler.view_company")
                .allow(List.of("authorize", "revoke", "mode"), "has_model_or_domain_or_obj_perms:xhandler.manage_pse");
        policy("receptions", ReceptionResource.class, Model.RECEPTION, "receptionId")
                .allow(List.of("receive"), "has_model_or_domain_perms:xhandler.add_reception")
                .allow(List.of("list"), "has_model_or_domain_perms:xhandler.view_reception")
                .allow(List.of("get", "file"), "has_model_or_domain_or_obj_perms:xhandler.view_reception");
        policy("reports", ReportResource.class, Model.REPORT, "reportId")
                .allow(List.of("create"), "has_model_or_domain_perms:xhandler.run_report")
                .allow(List.of("list"), "has_model_or_domain_perms:xhandler.view_report")
                .allow(List.of("get", "file"), "has_model_or_domain_or_obj_perms:xhandler.view_report");
        policy("sender-domains", SenderDomainResource.class, Model.SENDER_DOMAIN, null)
                .allow(List.of("add", "verify"), "has_model_or_domain_perms:xhandler.change_senderdomain")
                .allow(List.of("list"), "has_model_or_domain_perms:xhandler.view_senderdomain");
        policy("sending-holds", SendingHoldResource.class, Model.SENDING_HOLD, "holdId")
                .allow(List.of("list", "get"), "has_model_or_domain_perms:xhandler.view_sendinghold")
                .allow(List.of("create"), "has_model_or_domain_perms:xhandler.add_sendinghold")
                .allow(List.of("delete"), "has_model_or_domain_or_obj_perms:xhandler.delete_sendinghold")
                .creationHook("add_roles_for_object_creator", List.of("xhandler.sendinghold_owner"));
        policy("sire", SireResource.class, Model.SIRE, null)
                .allow(List.of("requestProposal"), "has_model_or_domain_perms:xhandler.request_sire")
                .allow(List.of("replace"), "has_model_or_domain_perms:xhandler.change_sire")
                .allow(List.of("get", "list", "file"), "has_model_or_domain_perms:xhandler.view_sire");
        policy("webhooks", WebhookResource.class, Model.WEBHOOK, "webhookId")
                .allow(List.of("create"), "has_model_or_domain_perms:xhandler.change_webhook")
                .allow(List.of("list"), "has_model_or_domain_perms:xhandler.view_webhook")
                .allow(List.of("get", "deliveries"), "has_model_or_domain_or_obj_perms:xhandler.view_webhook")
                .allow(List.of("delete", "test"), "has_model_or_domain_or_obj_perms:xhandler.change_webhook")
                .allow(List.of("redeliver"), "has_model_or_domain_or_obj_perms:xhandler.redeliver_webhook");
    }
}
