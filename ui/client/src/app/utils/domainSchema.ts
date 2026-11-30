import { type InferType, object, string } from "yup";

/** The API's domain name: a path segment, case-sensitive (`CreateDomain.name`'s pattern). */
export const DOMAIN_NAME_PATTERN = /^[-a-zA-Z0-9_]+$/;

export const DOMAIN_NAME_HELPER =
  "Letras, números, guiones y guiones bajos, hasta 50 caracteres. Aparece en la dirección.";

/** `CreateDomain` / `UpdateDomain`: the name (slug) and an optional description. */
export const domainSchema = object({
  name: string()
    .trim()
    .required("Ingresa el nombre del dominio")
    .max(50, "Como máximo 50 caracteres")
    .matches(
      DOMAIN_NAME_PATTERN,
      "Usa solo letras, números, guiones y guiones bajos",
    ),
  description: string()
    .trim()
    .max(200, "Como máximo 200 caracteres")
    .default(""),
});

export type IDomainValues = InferType<typeof domainSchema>;
