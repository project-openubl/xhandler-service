import * as yup from "yup";

/** The domain's locked roles a domain owner may hand out on the Domain object (pulpcore's). */
export const DOMAIN_OBJECT_ROLES = [
  { value: "xhandler.domain_owner", label: "Propietario del dominio" },
  { value: "xhandler.domain_viewer", label: "Lector del dominio" },
] as const;

export interface IDomainRoleValues {
  role: string;
  users: string;
  groups: string;
}

/** Comma- or space-separated names, without blanks or repeats. */
export const splitNames = (value: string): string[] => [
  ...new Set(
    value
      .split(/[\s,]+/)
      .map((name) => name.trim())
      .filter(Boolean),
  ),
];

export const domainRoleSchema: yup.ObjectSchema<IDomainRoleValues> = yup
  .object({
    role: yup.string().required("Elige un rol"),
    users: yup.string().default(""),
    groups: yup.string().default(""),
  })
  .test(
    "someone",
    "Indica al menos un usuario o un grupo",
    (values) =>
      splitNames(values.users ?? "").length +
        splitNames(values.groups ?? "").length >
      0,
  );
