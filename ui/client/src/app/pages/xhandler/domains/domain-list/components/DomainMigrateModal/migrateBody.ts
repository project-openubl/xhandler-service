import type { MigrateDomainStorage } from "@app/client/xhandler";
import type { IMigrateValues } from "@app/utils/domainSchema";
import { toSettingsBody } from "@app/utils/storageBackends";

/** The migrate request (pulpcore's DomainBackendMigratorSerializer): the target class and all its settings. */
export const toMigrateBody = (
  values: IMigrateValues,
): MigrateDomainStorage => ({
  storage_class: values.storage_class,
  storage_settings: toSettingsBody(
    values.storage_class,
    values.storage_settings,
  ),
});
