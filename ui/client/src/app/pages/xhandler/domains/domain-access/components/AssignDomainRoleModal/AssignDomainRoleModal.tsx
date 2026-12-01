import type React from "react";
import { useId, useState } from "react";
import { Controller, useForm, useWatch } from "react-hook-form";

import { yupResolver } from "@hookform/resolvers/yup";

import {
  Button,
  Form,
  FormGroup,
  FormHelperText,
  HelperText,
  HelperTextItem,
  Modal,
  ModalBody,
  ModalFooter,
  ModalHeader,
} from "@patternfly/react-core";

import type { DomainRoleView } from "@app/client/xhandler";
import { FormSubmitError } from "@app/components/FormSubmitError";
import { TypeaheadSelect } from "@app/components/TypeaheadSelect";
import { DROPDOWN_PAGE_SIZE } from "@app/constants";
import { useDebouncedValue } from "@app/hooks/useDebouncedValue";
import { useGlobalPermissions } from "@app/hooks/useGlobalPermissions";
import { useNotifications } from "@app/hooks/useNotifications";
import { useSubmitError } from "@app/hooks/useSubmitError";
import {
  useDomainPrincipalsLookup,
  useDomainRoleAddMutation,
} from "@app/queries/xhandler/domainRoles";
import { useRolesListQuery } from "@app/queries/xhandler/roles";
import { getMutationErrorMessage } from "@app/utils/apiError";

import {
  assignDomainRoleSchema,
  type IAssignDomainRoleValues,
} from "./assignDomainRoleSchema";
import { PrincipalLookup } from "./PrincipalLookup";
import { roleOptions } from "./roleOptions";

interface IAssignDomainRoleModalProps {
  isOpen: boolean;
  /** The domain's name, for the title and toasts. */
  domain: string;
  /** The roles already held on the domain, offered as choices. */
  held: DomainRoleView[];
  onClose: () => void;
}

/** Gives one role on the domain to users and groups named exactly (pulpcore's `add_role`). */
export const AssignDomainRoleModal: React.FC<IAssignDomainRoleModalProps> = ({
  isOpen,
  ...props
}) => (
  <Modal
    isOpen={isOpen}
    onClose={props.onClose}
    variant="medium"
    aria-labelledby="assign-domain-role-title"
  >
    {isOpen ? <AssignDomainRoleForm {...props} /> : null}
  </Modal>
);

type IAssignDomainRoleFormProps = Omit<IAssignDomainRoleModalProps, "isOpen">;

const AssignDomainRoleForm: React.FC<IAssignDomainRoleFormProps> = ({
  domain,
  held,
  onClose,
}) => {
  const formId = useId();
  const { addNotification } = useNotifications();
  const { submitError, setSubmitError, clearSubmitError } = useSubmitError();
  const { can } = useGlobalPermissions();
  const lookup = useDomainPrincipalsLookup();
  const [roleTerm, setRoleTerm] = useState("");
  const debouncedRoleTerm = useDebouncedValue({ value: roleTerm.trim() });
  // Only those who may read roles get the catalog; the others pick a locked or held role
  const canListRoles = can("xhandler.view_role");
  const listed = useRolesListQuery({
    params: {
      limit: DROPDOWN_PAGE_SIZE,
      offset: 0,
      name: debouncedRoleTerm || undefined,
    },
    options: { enabled: canListRoles },
  });

  const {
    control,
    handleSubmit,
    setValue,
    formState: { errors, isSubmitted },
  } = useForm<IAssignDomainRoleValues>({
    resolver: yupResolver(assignDomainRoleSchema),
    defaultValues: { role: "", users: [], groups: [] },
    mode: "onSubmit",
  });
  const [users, groups] = useWatch({ control, name: ["users", "groups"] });

  const addRole = useDomainRoleAddMutation({
    onSuccess: (data) =>
      addNotification({
        variant: "success",
        title: `Se asignó el rol ${data.role} en el dominio ${domain}`,
      }),
    onError: (error) =>
      setSubmitError(
        getMutationErrorMessage({
          error,
          fallback: "No se pudo asignar el rol",
        }),
      ),
  });

  const onSubmit = (values: IAssignDomainRoleValues) => {
    clearSubmitError();
    addRole.mutate(
      { role: values.role, users: values.users, groups: values.groups },
      { onSuccess: onClose },
    );
  };

  const known = [
    ...held.map((item) => ({ name: item.role, description: item.description })),
    ...(listed.data?.results ?? []).map((role) => ({
      name: role.name,
      description: role.description,
    })),
  ];

  return (
    <>
      <ModalHeader
        title="Asignar rol"
        labelId="assign-domain-role-title"
        description={`Da un rol en el dominio ${domain} a usuarios y grupos.`}
      />
      <ModalBody>
        <Form
          id={formId}
          onSubmit={(event) => void handleSubmit(onSubmit)(event)}
        >
          <FormSubmitError error={submitError} />
          <Controller
            control={control}
            name="role"
            render={({ field, fieldState }) => (
              <FormGroup label="Rol" fieldId="domain-role" isRequired>
                <TypeaheadSelect
                  id="domain-role"
                  ariaLabel="Rol"
                  placeholder="Elige o escribe un rol"
                  options={roleOptions({ known, term: roleTerm })}
                  value={field.value}
                  onChange={field.onChange}
                  onFilterChange={setRoleTerm}
                  isLoading={listed.isFetching}
                />
                <FormHelperText>
                  <HelperText>
                    <HelperTextItem
                      variant={fieldState.error ? "error" : "default"}
                    >
                      {fieldState.error?.message ??
                        "Los roles bloqueados de dominio primero: propietario, administrador, operador y lector."}
                    </HelperTextItem>
                  </HelperText>
                </FormHelperText>
              </FormGroup>
            )}
          />
          <FormGroup
            label="Usuarios y grupos"
            fieldId="domain-role-principals"
            role="group"
          >
            <PrincipalLookup
              id="domain-role-principals"
              lookup={lookup}
              users={users}
              groups={groups}
              onChange={(next) => {
                const options = { shouldValidate: isSubmitted };
                setValue("users", next.users, options);
                setValue("groups", next.groups, options);
              }}
            />
            {errors.groups ? (
              <FormHelperText>
                <HelperText>
                  <HelperTextItem variant="error">
                    {errors.groups.message}
                  </HelperTextItem>
                </HelperText>
              </FormHelperText>
            ) : null}
          </FormGroup>
        </Form>
      </ModalBody>
      <ModalFooter>
        <Button
          variant="primary"
          type="submit"
          form={formId}
          isLoading={addRole.isPending}
          isDisabled={addRole.isPending}
        >
          Asignar
        </Button>
        <Button variant="link" onClick={onClose}>
          Cancelar
        </Button>
      </ModalFooter>
    </>
  );
};
