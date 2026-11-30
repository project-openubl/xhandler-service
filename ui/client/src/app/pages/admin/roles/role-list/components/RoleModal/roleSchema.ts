import * as yup from "yup";

export interface IRoleValues {
  name: string;
  description: string;
  permissions: string[];
}

/** A role (`RoleRequest`): a name up to 128 characters, at most 500 of description, a permission. */
export const roleSchema: yup.ObjectSchema<IRoleValues> = yup.object({
  name: yup
    .string()
    .trim()
    .required("Ingresa el nombre del rol.")
    .max(128, "Usa como mucho 128 caracteres."),
  description: yup
    .string()
    .defined()
    .max(500, "Usa como mucho 500 caracteres."),
  permissions: yup
    .array(yup.string().required())
    .defined()
    .min(1, "Elige al menos un permiso."),
});
