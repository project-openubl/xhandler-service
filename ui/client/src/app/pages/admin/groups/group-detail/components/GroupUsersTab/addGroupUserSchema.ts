import * as yup from "yup";

export interface IAddGroupUserValues {
  username: string;
}

export const addGroupUserSchema: yup.ObjectSchema<IAddGroupUserValues> =
  yup.object({
    username: yup.string().trim().required("Ingresa el nombre de usuario."),
  });
