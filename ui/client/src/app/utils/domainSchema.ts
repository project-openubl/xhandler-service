import { boolean, type InferType, mixed, object, string } from "yup";

import { STORAGE_CLASSES, type StorageClass } from "./storageBackends";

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

/** The domain's create and edit form, as pulp-ui-2's DomainModal; settings are checked per backend on submit. */
export const domainFormSchema = object({
  name: nameField,
  description: string()
    .trim()
    .max(200, "Como máximo 200 caracteres")
    .default(""),
  xh_labels: mixed<Record<string, string>>().default(() => ({})),
  storage_class: string<StorageClass>()
    .oneOf(STORAGE_CLASSES, "Elige un almacenamiento")
    .required("Elige un almacenamiento")
    .default("xhandler.storage.FileSystem"),
  storage_settings: mixed<Record<string, string>>().default(() => ({})),
  redirect_to_object_storage: boolean().default(true),
});

export type IDomainFormValues = InferType<typeof domainFormSchema>;

/** `POST …/domains/migrate`: where to move the domain's files (pulpcore's migrator). */
export const migrateSchema = object({
  storage_class: string<StorageClass>()
    .oneOf(STORAGE_CLASSES, "Elige un almacenamiento")
    .required("Elige un almacenamiento")
    .default("xhandler.storage.S3"),
  storage_settings: mixed<Record<string, string>>().default(() => ({})),
});

export type IMigrateValues = InferType<typeof migrateSchema>;
