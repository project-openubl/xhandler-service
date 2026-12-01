import type React from "react";
import { useId, useState } from "react";
import { Controller, useForm } from "react-hook-form";

import { yupResolver } from "@hookform/resolvers/yup";

import {
  Button,
  Card,
  CardBody,
  CardTitle,
  Content,
  ContentVariants,
  Form,
  FormGroup,
  FormSelect,
  FormSelectOption,
  Label,
  LabelGroup,
  Modal,
  ModalBody,
  ModalFooter,
  ModalHeader,
  Stack,
  StackItem,
} from "@patternfly/react-core";
import { DataView, DataViewTable } from "@patternfly/react-data-view";
import UserIcon from "@patternfly/react-icons/dist/esm/icons/user-icon";
import UsersIcon from "@patternfly/react-icons/dist/esm/icons/users-icon";

import type { Domain } from "@app/client/xhandler";
import { ControlledTextField } from "@app/components/ControlledTextField";
import { dataViewBodyStates } from "@app/components/dataViewStates";
import { FormSubmitError } from "@app/components/FormSubmitError";
import { GatedButton } from "@app/components/GatedButton";
import { TableEmptyState } from "@app/components/TableEmptyState";
import { useDomainPermissions } from "@app/hooks/useDomainPermissions";
import { useNotifications } from "@app/hooks/useNotifications";
import { useSubmitError } from "@app/hooks/useSubmitError";
import {
  useDomainAddRoleMutation,
  useDomainObjectRolesQuery,
  useDomainRemoveRoleMutation,
} from "@app/queries/xhandler/domains";
import { getMutationErrorMessage } from "@app/utils/apiError";

import {
  DOMAIN_OBJECT_ROLES,
  domainRoleSchema,
  type IDomainRoleValues,
  splitNames,
} from "./domainRoleSchema";

interface IDomainAccessCardProps {
  domain: Domain;
}

const roleLabel = (role: string) =>
  DOMAIN_OBJECT_ROLES.find((r) => r.value === role)?.label ?? role;

/**
 * Who holds which role on the domain itself, as pulp-ui-2's ObjectAccessPanel: granting and
 * revoking need `manage_roles_domain` (domain owners), not the superuser.
 */
export const DomainAccessCard: React.FC<IDomainAccessCardProps> = ({
  domain,
}) => {
  const { addNotification } = useNotifications();
  const { can, disabledProps } = useDomainPermissions();
  const canManage = can("xhandler.manage_roles_domain");
  const [isAdding, setIsAdding] = useState(false);
  const { data, isLoading, error } = useDomainObjectRolesQuery({
    domain,
    enabled: canManage,
  });
  const remove = useDomainRemoveRoleMutation({
    onSuccess: (_data, { body }) =>
      addNotification({
        variant: "success",
        title: `Se quitó el rol ${roleLabel(body.role)} a ${[...(body.users ?? []), ...(body.groups ?? [])].join(", ")}`,
      }),
    onError: (err) =>
      addNotification({
        variant: "danger",
        ...getMutationErrorMessage({
          error: err,
          fallback: "No se pudo quitar el rol",
        }),
      }),
  });
  const roles = data?.roles ?? [];

  const rows = roles.map((entry) => ({
    id: entry.role,
    row: [
      { cell: roleLabel(entry.role) },
      {
        cell: (
          <LabelGroup numLabels={10}>
            {entry.users.map((user) => (
              <Label
                key={`user-${user}`}
                icon={<UserIcon />}
                onClose={() =>
                  remove.mutate({
                    domain,
                    body: { role: entry.role, users: [user] },
                  })
                }
                closeBtnAriaLabel={`Quitar ${user} de ${roleLabel(entry.role)}`}
              >
                {user}
              </Label>
            ))}
            {entry.groups.map((group) => (
              <Label
                key={`group-${group}`}
                icon={<UsersIcon />}
                onClose={() =>
                  remove.mutate({
                    domain,
                    body: { role: entry.role, groups: [group] },
                  })
                }
                closeBtnAriaLabel={`Quitar ${group} de ${roleLabel(entry.role)}`}
              >
                {group}
              </Label>
            ))}
          </LabelGroup>
        ),
      },
    ],
  }));

  const { activeState, bodyStates } = dataViewBodyStates({
    columnCount: 2,
    isLoading: canManage && isLoading,
    error,
    isEmpty: rows.length === 0,
    emptyState: (
      <TableEmptyState
        title={
          canManage
            ? "Nadie tiene roles sobre el dominio"
            : "Sin acceso a esta lista"
        }
      />
    ),
  });

  return (
    <Card>
      <CardTitle component="h2">Acceso al dominio</CardTitle>
      <CardBody>
        <Stack hasGutter>
          <StackItem>
            <Content component={ContentVariants.p}>
              Quién tiene un rol sobre el dominio mismo. Los roles para trabajar
              dentro del dominio (empresas, comprobantes) los asigna un
              administrador de la plataforma.
            </Content>
          </StackItem>
          <StackItem>
            <GatedButton
              variant="secondary"
              onClick={() => setIsAdding(true)}
              {...disabledProps("xhandler.manage_roles_domain")}
            >
              Asignar rol
            </GatedButton>
          </StackItem>
          <StackItem>
            <DataView activeState={activeState}>
              <DataViewTable
                aria-label="Roles sobre el dominio"
                columns={[
                  { cell: "Rol", props: { width: 40 } },
                  { cell: "Usuarios y grupos", props: { width: 60 } },
                ]}
                rows={rows}
                bodyStates={bodyStates}
              />
            </DataView>
          </StackItem>
        </Stack>
      </CardBody>
      <Modal
        isOpen={isAdding}
        onClose={() => setIsAdding(false)}
        variant="small"
        aria-labelledby="domain-role-modal-title"
      >
        {isAdding ? (
          <AddDomainRoleForm
            domain={domain}
            onClose={() => setIsAdding(false)}
          />
        ) : null}
      </Modal>
    </Card>
  );
};

interface IAddDomainRoleFormProps {
  domain: Domain;
  onClose: () => void;
}

const AddDomainRoleForm: React.FC<IAddDomainRoleFormProps> = ({
  domain,
  onClose,
}) => {
  const formId = useId();
  const { addNotification } = useNotifications();
  const { submitError, setSubmitError, clearSubmitError } = useSubmitError();
  const { control, handleSubmit, formState } = useForm<IDomainRoleValues>({
    resolver: yupResolver(domainRoleSchema),
    defaultValues: {
      role: DOMAIN_OBJECT_ROLES[1].value,
      users: "",
      groups: "",
    },
  });
  const add = useDomainAddRoleMutation({
    onSuccess: (data) =>
      addNotification({
        variant: "success",
        title: `Se asignó el rol ${roleLabel(data.role)}`,
      }),
    onError: (error) =>
      setSubmitError(
        getMutationErrorMessage({
          error,
          fallback: "No se pudo asignar el rol",
        }),
      ),
  });

  const onSubmit = (values: IDomainRoleValues) => {
    clearSubmitError();
    add.mutate(
      {
        domain,
        body: {
          role: values.role,
          users: splitNames(values.users),
          groups: splitNames(values.groups),
        },
      },
      { onSuccess: onClose },
    );
  };

  return (
    <>
      <ModalHeader title="Asignar rol" labelId="domain-role-modal-title" />
      <ModalBody>
        <Form
          id={formId}
          onSubmit={(event) => void handleSubmit(onSubmit)(event)}
        >
          <FormSubmitError error={submitError} />
          {formState.errors.root?.message ? (
            <Content component={ContentVariants.small}>
              {formState.errors.root.message}
            </Content>
          ) : null}
          <FormGroup label="Rol" fieldId={`${formId}-role`} isRequired>
            <Controller
              control={control}
              name="role"
              render={({ field }) => (
                <FormSelect
                  id={`${formId}-role`}
                  value={field.value}
                  onChange={(_event, value) => field.onChange(value)}
                  aria-label="Rol"
                >
                  {DOMAIN_OBJECT_ROLES.map((role) => (
                    <FormSelectOption
                      key={role.value}
                      value={role.value}
                      label={role.label}
                    />
                  ))}
                </FormSelect>
              )}
            />
          </FormGroup>
          <ControlledTextField
            control={control}
            name="users"
            label="Usuarios"
            helperText="Nombres de usuario, separados por comas."
            autoComplete="off"
          />
          <ControlledTextField
            control={control}
            name="groups"
            label="Grupos"
            helperText="Nombres de grupo, separados por comas."
            autoComplete="off"
          />
        </Form>
      </ModalBody>
      <ModalFooter>
        <Button
          variant="primary"
          type="submit"
          form={formId}
          isLoading={add.isPending}
          isDisabled={add.isPending}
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
