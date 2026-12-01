import { boolean, type InferType, mixed, object, string } from "yup";

/** The API's domain name: a path segment, case-sensitive (`CreateDomain.name`'s pattern). */
export const DOMAIN_NAME_PATTERN = /^[-a-zA-Z0-9_]+$/;

/** Names pulpcore reserves (`DomainSerializer.validate_name`), in any case. */
export const RESERVED_DOMAIN_NAMES = ["api", "content"] as const;

export const DOMAIN_NAME_HELPER =
  "Letras, números, guiones y guiones bajos, hasta 50 caracteres; no puede ser «api» ni «content». Aparece en la dirección.";

/** pulpcore's pulp_labels keys: letters, digits, underscores, spaces, hyphens and dots. */
export const LABEL_KEY_PATTERN = /^[\p{L}\p{N}_ .-]+$/u;

/** A label's problem as the API words it (pulpcore's pulp_labels_validator), or null. */
export const labelError = ({
  key,
  value,
}: {
  key: string;
  value: string;
}): string | null => {
  if (!LABEL_KEY_PATTERN.test(key)) {
    return "La clave solo admite letras, números, guiones bajos, espacios, guiones y puntos";
  }
  if (value.includes("(") || value.includes(")")) {
    return "El valor no puede tener paréntesis";
  }
  return null;
};

/** `storage_class`: the installation's storage or the domain's own S3 bucket (pulpcore's). */
export const STORAGE_CLASSES = ["default", "s3"] as const;
export type StorageClass = (typeof STORAGE_CLASSES)[number];

export const isStorageClass = (value: string): value is StorageClass =>
  (STORAGE_CLASSES as readonly string[]).includes(value);

/** A bucket name as the API accepts it (S3's rules). */
const BUCKET_PATTERN = /^[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]$/;

const nameField = string()
  .trim()
  .required("Ingresa el nombre del dominio")
  .max(50, "Como máximo 50 caracteres")
  .matches(
    DOMAIN_NAME_PATTERN,
    "Usa solo letras, números, guiones y guiones bajos",
  )
  .test(
    "reserved",
    "El nombre no puede ser «api» ni «content»",
    (value) =>
      !(RESERVED_DOMAIN_NAMES as readonly string[]).includes(
        (value ?? "").toLowerCase(),
      ),
  );

/** An S3 bucket's settings (pulpcore's AmazonS3SettingsSerializer); the keys are write-only. */
const s3Settings = ({ isRequired }: { isRequired: boolean }) => {
  const endpoint = string()
    .trim()
    .url("Ingresa una URL, p. ej. https://s3.us-east-1.amazonaws.com");
  const bucket = string()
    .trim()
    .test(
      "bucket",
      "Minúsculas, números, puntos y guiones; de 3 a 63 caracteres",
      (value) => !value || BUCKET_PATTERN.test(value),
    );
  return object({
    endpoint: (isRequired
      ? endpoint.required("Ingresa la URL del servicio S3")
      : endpoint
    ).default(""),
    bucket: (isRequired
      ? bucket.required("Ingresa el bucket")
      : bucket
    ).default(""),
    region: string().trim().max(100, "Como máximo 100 caracteres").default(""),
    access_key: string()
      .trim()
      .max(500, "Como máximo 500 caracteres")
      .default(""),
    secret_key: string()
      .trim()
      .max(500, "Como máximo 500 caracteres")
      .default("")
      .test(
        "pair",
        "Escribe la clave de acceso y la clave secreta, o ninguna",
        (value, context) =>
          !(context.parent as { access_key?: string }).access_key === !value,
      ),
  });
};

/** Required only with an S3 storage class. */
export const storageSettingsSchema = s3Settings({ isRequired: false }).when(
  "storage_class",
  ([storageClass]: unknown[]) =>
    s3Settings({ isRequired: storageClass === "s3" }),
);

export type IStorageSettingsValues = InferType<typeof storageSettingsSchema>;

/** The domain's create and edit form, as pulp-ui-2's DomainModal. */
export const domainFormSchema = object({
  name: nameField,
  description: string()
    .trim()
    .max(200, "Como máximo 200 caracteres")
    .default(""),
  labels: mixed<Record<string, string>>().default(() => ({})),
  storage_class: string<StorageClass>()
    .oneOf(STORAGE_CLASSES, "Elige un almacenamiento")
    .required("Elige un almacenamiento")
    .default("default"),
  storage_settings: storageSettingsSchema,
  redirect_to_object_storage: boolean().default(true),
});

export type IDomainFormValues = InferType<typeof domainFormSchema>;

/** `POST …/migrate`: where to move the domain's files (pulpcore's migrator). */
export const migrateSchema = object({
  storage_class: string<StorageClass>()
    .oneOf(STORAGE_CLASSES, "Elige un almacenamiento")
    .required("Elige un almacenamiento")
    .default("s3"),
  storage_settings: storageSettingsSchema,
});

export type IMigrateValues = InferType<typeof migrateSchema>;
