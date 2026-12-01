/**
 * pulpcore's storage backends as pulp-ui-2's storageBackends: each `storage_class` and the
 * `storage_settings` fields the form shows, with the server's names and required flags
 * (xhandler's StorageBackends). Secrets are write-only: the API reports them in `hidden_fields`.
 */
export const STORAGE_CLASSES = [
  "xhandler.storage.FileSystem",
  "xhandler.storage.S3",
  "xhandler.storage.Azure",
] as const;

export type StorageClass = (typeof STORAGE_CLASSES)[number];

export const isStorageClass = (value: string): value is StorageClass =>
  (STORAGE_CLASSES as readonly string[]).includes(value);

export interface IStorageSettingField {
  /** The literal key sent inside `storage_settings`. */
  key: string;
  label: string;
  required?: boolean;
  /** Write-only: never returned, `hidden_fields` says whether it is set. */
  isSecret?: boolean;
  isNumber?: boolean;
  helperText?: string;
}

export interface IStorageBackend {
  value: StorageClass;
  label: string;
  settingsFields: IStorageSettingField[];
}

export const STORAGE_BACKENDS: IStorageBackend[] = [
  {
    value: "xhandler.storage.FileSystem",
    label: "Sistema de archivos",
    settingsFields: [
      {
        key: "location",
        label: "Ubicación",
        required: true,
        helperText:
          "Directorio en el servidor donde se guardan los archivos del dominio, p. ej. /var/lib/xhandler/mi-dominio.",
      },
    ],
  },
  {
    value: "xhandler.storage.S3",
    label: "Amazon S3",
    settingsFields: [
      { key: "bucket_name", label: "Bucket", required: true },
      {
        key: "access_key",
        label: "Clave de acceso",
        required: true,
        isSecret: true,
      },
      {
        key: "secret_key",
        label: "Clave secreta",
        required: true,
        isSecret: true,
      },
      {
        key: "region_name",
        label: "Región",
        helperText: "Opcional; por omisión us-east-1.",
      },
      {
        key: "endpoint_url",
        label: "URL del servicio",
        helperText: "Para servicios compatibles con S3; una dirección pública.",
      },
      {
        key: "querystring_expire",
        label: "Validez de los enlaces de descarga (segundos)",
        isNumber: true,
        helperText: "Opcional; por omisión 3600.",
      },
    ],
  },
  {
    value: "xhandler.storage.Azure",
    label: "Azure Blob",
    settingsFields: [
      { key: "azure_container", label: "Contenedor", required: true },
      { key: "account_name", label: "Cuenta", required: true, isSecret: true },
      {
        key: "account_key",
        label: "Clave de la cuenta",
        required: true,
        isSecret: true,
      },
      {
        key: "connection_string",
        label: "Cadena de conexión",
        isSecret: true,
        helperText: "Opcional: para un endpoint propio (su BlobEndpoint).",
      },
    ],
  },
];

export const STORAGE_BACKEND_BY_CLASS = Object.fromEntries(
  STORAGE_BACKENDS.map((backend) => [backend.value, backend]),
) as Record<StorageClass, IStorageBackend>;

/** A storage class's label, or the raw value when it is unknown. */
export const storageClassLabel = (value: string | undefined): string =>
  (value && isStorageClass(value)
    ? STORAGE_BACKEND_BY_CLASS[value].label
    : value) || "-";

/** `hidden_fields` of a domain's `storage_settings`: which secrets are set. */
export const hiddenFieldsSet = (
  settings: Record<string, unknown> | undefined,
): Set<string> =>
  new Set(
    (
      (settings?.hidden_fields as
        { name?: string; is_set?: boolean }[] | undefined) ?? []
    )
      .filter((field) => field.is_set)
      .map((field) => field.name ?? ""),
  );

/** The form's values for a domain's stored settings: every shown one as text, secrets empty. */
export const toSettingsValues = (
  settings: Record<string, unknown> | undefined,
): Record<string, string> =>
  Object.fromEntries(
    Object.entries(settings ?? {})
      .filter(
        ([key, value]) =>
          key !== "hidden_fields" && value !== null && value !== undefined,
      )
      .map(([key, value]) => [key, String(value)]),
  );

/** The settings to send for `storageClass`: the form's non-empty values of its fields, numbers as numbers. */
export const toSettingsBody = (
  storageClass: StorageClass,
  values: Record<string, string>,
): Record<string, unknown> =>
  Object.fromEntries(
    STORAGE_BACKEND_BY_CLASS[storageClass].settingsFields
      .map((field) => [field, (values[field.key] ?? "").trim()] as const)
      .filter(([, value]) => value !== "")
      .map(([field, value]) => [
        field.key,
        field.isNumber ? Number(value) : value,
      ]),
  );

/**
 * The required settings of `storageClass` the form lacks; a secret already stored (`set`)
 * isn't required again, as pulpcore merges an update over the stored settings.
 */
export const missingSettings = ({
  storageClass,
  values,
  set,
}: {
  storageClass: StorageClass;
  values: Record<string, string>;
  set: Set<string>;
}): IStorageSettingField[] =>
  STORAGE_BACKEND_BY_CLASS[storageClass].settingsFields.filter(
    (field) =>
      field.required &&
      !(values[field.key] ?? "").trim() &&
      !(field.isSecret && set.has(field.key)),
  );
