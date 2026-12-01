import type React from "react";
import { useId } from "react";
import { Controller, useForm } from "react-hook-form";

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
  Spinner,
} from "@patternfly/react-core";

import type { RoleView } from "@app/client/xhandler";
import { ControlledTextField } from "@app/components/ControlledTextField";
import { FormSubmitError } from "@app/components/FormSubmitError";
import { useNotifications } from "@app/hooks/useNotifications";
import { useSubmitError } from "@app/hooks/useSubmitError";
import {
  usePermissionsQuery,
  useRoleCreateMutation,
  useRoleUpdateMutation,
} from "@app/queries/xhandler/roles";
import {
  getApiFieldErrors,
  getMutationErrorMessage,
} from "@app/utils/apiError";

import { PermissionPicker } from "./PermissionPicker";
import { type IRoleValues, roleSchema } from "./roleSchema";

interface IRoleModalProps {
  isOpen: boolean;
  /** The role to edit; none creates one. Locked roles are never edited. */
  role?: RoleView;
  onClose: () => void;
}

/** Creates (`xhandler.add_role`) or edits (`xhandler.change_role`) a role and its permissions. */
export const RoleModal: React.FC<IRoleModalProps> = ({
  isOpen,
  role,
  onClose,
}) => (
  <Modal
    isOpen={isOpen}
    onClose={onClose}
    variant="medium"
    aria-labelledby="role-modal-title"
  >
    {isOpen ? <RoleForm role={role} onClose={onClose} /> : null}
  </Modal>
);

interface IRoleFormProps {
  role?: RoleView;
  onClose: () => void;
}

const RoleForm: React.FC<IRoleFormProps> = ({ role, onClose }) => {
  const formId = useId();
  const { addNotification } = useNotifications();
  const { submitError, setSubmitError, clearSubmitError } = useSubmitError();
  const permissions = usePermissionsQuery();
  const { control, handleSubmit, setError } = useForm<IRoleValues>({
    resolver: yupResolver(roleSchema),
    defaultValues: {
      name: role?.name ?? "",
      description: role?.description ?? "",
      permissions: role?.permissions ?? [],
    },
    mode: "onTouched",
  });

  const onError = (error: unknown) => {
    const message = getMutationErrorMessage({
      error,
      fallback: role ? "No se pudo guardar el rol" : "No se pudo crear el rol",
    });
    // A field error (pulpcore's 400 `{name: [...]}`, e.g. a taken name) shows on its field
    const nameErrors = getApiFieldErrors(error).name;
    if (nameErrors) {
      setError("name", { message: nameErrors.join(" ") });
      return;
    }
    setSubmitError(message);
  };
  const create = useRoleCreateMutation({
    onSuccess: (data) =>
      addNotification({
        variant: "success",
        title: `Se creó el rol ${data.name}`,
      }),
    onError,
  });
  const update = useRoleUpdateMutation({
    onSuccess: (data) =>
      addNotification({
        variant: "success",
        title: `Se guardó el rol ${data.name}`,
      }),
    onError,
  });
  const isPending = create.isPending || update.isPending;

  const onSubmit = (values: IRoleValues) => {
    clearSubmitError();
    const body = {
      name: values.name.trim(),
      description: values.description.trim() || undefined,
      permissions: values.permissions,
    };
    if (role) {
      update.mutate({ role, body }, { onSuccess: onClose });
    } else {
      create.mutate(body, { onSuccess: onClose });
    }
  };

  return (
    <>
      <ModalHeader
        title={role ? "Editar rol" : "Nuevo rol"}
        labelId="role-modal-title"
        description="Un rol reúne permisos; se asigna a usuarios y grupos, global o en un dominio."
      />
      <ModalBody>
        <Form
          id={formId}
          onSubmit={(event) => void handleSubmit(onSubmit)(event)}
        >
          <FormSubmitError error={submitError} />
          <ControlledTextField
            control={control}
            name="name"
            label="Nombre"
            isRequired
            autoComplete="off"
            helperText="Por ejemplo, empresa.facturador."
          />
          <ControlledTextField
            control={control}
            name="description"
            label="Descripción"
          />
          <Controller
            control={control}
            name="permissions"
            render={({ field, fieldState }) => (
              <FormGroup
                label="Permisos"
                fieldId="role-permissions"
                isRequired
                role="group"
              >
                {permissions.isLoading ? (
                  <Spinner size="md" aria-label="Cargando permisos" />
                ) : permissions.error ? (
                  "No se pudieron cargar los permisos."
                ) : (
                  <PermissionPicker
                    id="role-permissions"
                    permissions={permissions.data ?? []}
                    value={field.value}
                    onChange={field.onChange}
                  />
                )}
                {fieldState.error ? (
                  <FormHelperText>
                    <HelperText>
                      <HelperTextItem variant="error">
                        {fieldState.error.message}
                      </HelperTextItem>
                    </HelperText>
                  </FormHelperText>
                ) : null}
              </FormGroup>
            )}
          />
        </Form>
      </ModalBody>
      <ModalFooter>
        <Button
          variant="primary"
          type="submit"
          form={formId}
          isLoading={isPending}
          isDisabled={isPending}
        >
          {role ? "Guardar" : "Crear"}
        </Button>
        <Button variant="link" onClick={onClose}>
          Cancelar
        </Button>
      </ModalFooter>
    </>
  );
};
