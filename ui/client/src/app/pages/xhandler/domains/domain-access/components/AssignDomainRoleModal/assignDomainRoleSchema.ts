import * as yup from "yup";

export interface IAssignDomainRoleValues {
  role: string;
  users: string[];
  groups: string[];
}

/** A role and at least one user or group to give it to (`DomainRoleRequest`). */
export const assignDomainRoleSchema: yup.ObjectSchema<IAssignDomainRoleValues> =
  yup.object({
    role: yup.string().trim().required("Elige un rol."),
    users: yup.array(yup.string().required()).defined(),
    groups: yup
      .array(yup.string().required())
      .defined()
      .test(
        "someone",
        "Agrega al menos un usuario o grupo.",
        (groups, context) =>
          groups.length +
            (context.parent as IAssignDomainRoleValues).users.length >
          0,
      ),
  });
