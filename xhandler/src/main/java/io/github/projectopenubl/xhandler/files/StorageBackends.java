package io.github.projectopenubl.xhandler.files;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * pulpcore's storage backends (serializers/domain.py: FileSystemSettingsSerializer,
 * AmazonS3SettingsSerializer, AzureSettingsSerializer) as data: each class, its settings with
 * pulp's names, types, defaults and which are write-only (secrets, shown as {@code hidden_fields}).
 * Only the settings this app's stores honour are accepted; any other key is "Unexpected field".
 */
public final class StorageBackends {

    public static final String FILE_SYSTEM = "xhandler.storage.FileSystem";
    public static final String S3 = "xhandler.storage.S3";
    public static final String AZURE = "xhandler.storage.Azure";

    /** pulp's BACKEND_CHOICES, in this app's names. */
    public static final List<String> CLASSES = List.of(FILE_SYSTEM, S3, AZURE);

    public enum Type { STRING, INTEGER, BOOLEAN }

    /** One setting: required, write-only (a secret), its default when omitted, whether blank is allowed. */
    public record Field(String name, Type type, boolean required, boolean writeOnly, Object defaultValue, boolean allowBlank) {}

    private static final Map<String, List<Field>> FIELDS = new LinkedHashMap<>();

    static {
        FIELDS.put(FILE_SYSTEM, List.of(
                new Field("location", Type.STRING, true, false, null, true),
                new Field("base_url", Type.STRING, false, false, "", true),
                new Field("file_permissions_mode", Type.INTEGER, false, false, 0644, false),
                new Field("directory_permissions_mode", Type.INTEGER, false, false, null, false)));
        FIELDS.put(S3, List.of(
                new Field("access_key", Type.STRING, true, true, null, false),
                new Field("secret_key", Type.STRING, false, true, null, false),
                new Field("bucket_name", Type.STRING, true, false, null, false),
                new Field("region_name", Type.STRING, false, false, null, false),
                new Field("endpoint_url", Type.STRING, false, false, null, false),
                new Field("querystring_auth", Type.BOOLEAN, false, false, true, false),
                new Field("querystring_expire", Type.INTEGER, false, false, 3600, false)));
        FIELDS.put(AZURE, List.of(
                new Field("account_name", Type.STRING, true, true, null, false),
                new Field("account_key", Type.STRING, true, true, null, false),
                new Field("azure_container", Type.STRING, true, false, null, false),
                new Field("azure_ssl", Type.BOOLEAN, false, false, true, false),
                new Field("endpoint_suffix", Type.STRING, false, false, "core.windows.net", false),
                // pulp shows it; it carries the account key, so here it is write-only too
                new Field("connection_string", Type.STRING, false, true, null, false),
                new Field("expiration_secs", Type.INTEGER, false, false, null, false),
                new Field("timeout", Type.INTEGER, false, false, 20, false)));
    }

    private StorageBackends() {}

    public static List<Field> fields(String storageClass) {
        return FIELDS.getOrDefault(storageClass, List.of());
    }

    public static boolean isSecret(String storageClass, String name) {
        return fields(storageClass).stream().anyMatch(f -> f.name().equals(name) && f.writeOnly());
    }
}
