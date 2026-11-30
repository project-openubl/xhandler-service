import * as yup from "yup";

export interface IGroupValues {
  name: string;
}

/** A group's name: required, up to 150 characters (`GroupRequest`). */
export const groupSchema: yup.ObjectSchema<IGroupValues> = yup.object({
  name: yup
    .string()
    .trim()
    .required("Ingresa el nombre del grupo.")
    .max(150, "Usa como mucho 150 caracteres."),
});
