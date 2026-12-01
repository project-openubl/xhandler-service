import type { MigrateDomainStorageWritable } from "@app/client/xhandler";
import type { IMigrateValues } from "@app/utils/domainSchema";

/** The migrate request: the target storage and, with S3, its settings. */
export const toMigrateBody = (
  values: IMigrateValues,
): MigrateDomainStorageWritable => ({
  storage_class: values.storage_class,
  storage_settings:
    values.storage_class === "s3"
      ? {
          endpoint: values.storage_settings.endpoint.trim(),
          bucket: values.storage_settings.bucket.trim(),
          region: values.storage_settings.region.trim() || undefined,
          access_key: values.storage_settings.access_key.trim() || undefined,
          secret_key: values.storage_settings.secret_key.trim() || undefined,
        }
      : undefined,
});
