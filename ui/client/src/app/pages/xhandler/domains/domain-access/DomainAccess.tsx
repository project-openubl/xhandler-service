import type React from "react";
import { useState } from "react";

import {
  Content,
  ContentVariants,
  Flex,
  FlexItem,
  Label,
  LabelGroup,
  PageSection,
} from "@patternfly/react-core";
import { DataView, DataViewTable } from "@patternfly/react-data-view";
import UserIcon from "@patternfly/react-icons/dist/esm/icons/user-icon";
import UsersIcon from "@patternfly/react-icons/dist/esm/icons/users-icon";

import { ConfirmActionModal } from "@app/components/ConfirmActionModal";
import { dataViewBodyStates } from "@app/components/dataViewStates";
import { DocumentTitle } from "@app/components/DocumentTitle";
import { DomainContextSelector } from "@app/components/DomainContextSelector";
import { GatedButton } from "@app/components/GatedButton";
import { TableEmptyState } from "@app/components/TableEmptyState";
import { UnauthorizedState } from "@app/components/UnauthorizedState";
import { useDomainPermissions } from "@app/hooks/useDomainPermissions";
import { useNotifications } from "@app/hooks/useNotifications";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";
import {
  useDomainRoleRemoveMutation,
  useDomainRolesListQuery,
} from "@app/queries/xhandler/domainRoles";
import { getMutationErrorMessage } from "@app/utils/apiError";
import type { DataViewTh } from "@app/utils/dataViewTypes";

import { AssignDomainRoleModal } from "./components/AssignDomainRoleModal";

/** One user or group losing one role. */
interface IRemoveTarget {
  role: string;
  kind: "user" | "group";
  name: string;
}

/**
 * Who holds which role on the domain: a row per role with its users and groups, with assign
 * and remove (pulpcore's object roles; pulp-ui-2's ObjectAccessPanel; ADR 0017). Needs
 * `xhandler.manage_roles_domain`; roles given globally aren't listed here.
 */
export const DomainAccess: React.FC = () => {
  const domain = useSelectedDomain();
  const { addNotification } = useNotifications();
  const { can, disabledProps } = useDomainPermissions();
  const canManage = can("xhandler.manage_roles_domain");
  const [isAssignOpen, setIsAssignOpen] = useState(false);
  const [removeTarget, setRemoveTarget] = useState<IRemoveTarget | null>(null);
  // Without the permission the list is a 403: show the unauthorized state instead of calling
  const { data, isLoading, error } = useDomainRolesListQuery({
    options: { enabled: canManage },
  });
  const held = data ?? [];

  const removeRole = useDomainRoleRemoveMutation({
    onSuccess: (_data, body) =>
      addNotification({
        variant: "success",
        title: `Se quitó el rol ${body.role} a ${[...(body.users ?? []), ...(body.groups ?? [])].join(", ")}`,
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

  const columns: DataViewTh[] = [
    { cell: "Rol", props: { width: 25 } },
    { cell: "Descripción", props: { width: 25 } },
    { cell: "Usuarios", props: { width: 25 } },
    { cell: "Grupos", props: { width: 25 } },
  ];

  const rows = held.map((entry) => ({
    id: entry.role,
    row: [
      { cell: entry.role, props: { modifier: "truncate" as const } },
      {
        cell: entry.description || "-",
        props: { modifier: "truncate" as const },
      },
      {
        cell: entry.users.length ? (
          <LabelGroup
            aria-label={`Usuarios con ${entry.role}`}
            numLabels={5}
            expandedText="Ver menos"
            collapsedText="${remaining} más"
          >
            {entry.users.map((user) => (
              <Label
                key={user.id}
                icon={<UserIcon />}
                onClose={() =>
                  setRemoveTarget({
                    role: entry.role,
                    kind: "user",
                    name: user.username,
                  })
                }
                closeBtnAriaLabel={`Quitar ${entry.role} a ${user.username}`}
              >
                {user.username}
              </Label>
            ))}
          </LabelGroup>
        ) : (
          "-"
        ),
      },
      {
        cell: entry.groups.length ? (
          <LabelGroup
            aria-label={`Grupos con ${entry.role}`}
            numLabels={5}
            expandedText="Ver menos"
            collapsedText="${remaining} más"
          >
            {entry.groups.map((group) => (
              <Label
                key={group.id}
                icon={<UsersIcon />}
                color="purple"
                onClose={() =>
                  setRemoveTarget({
                    role: entry.role,
                    kind: "group",
                    name: group.name,
                  })
                }
                closeBtnAriaLabel={`Quitar ${entry.role} al grupo ${group.name}`}
              >
                {group.name}
              </Label>
            ))}
          </LabelGroup>
        ) : (
          "-"
        ),
      },
    ],
  }));

  const { activeState, bodyStates } = dataViewBodyStates({
    columnCount: columns.length,
    isLoading,
    error,
    isEmpty: rows.length === 0,
    emptyState: (
      <TableEmptyState
        title="Nadie tiene roles en este dominio"
        body="Los roles globales también valen aquí, pero no se listan."
      />
    ),
  });

  return (
    <>
      <DocumentTitle title="Acceso" />
      <DomainContextSelector />
      <PageSection>
        <Flex
          justifyContent={{ default: "justifyContentSpaceBetween" }}
          alignItems={{ default: "alignItemsCenter" }}
        >
          <FlexItem>
            <Content component={ContentVariants.h1}>Acceso</Content>
            <Content component={ContentVariants.p}>
              Los roles que usuarios y grupos tienen en este dominio. Los roles
              globales también valen aquí, pero no se listan.
            </Content>
          </FlexItem>
          <FlexItem>
            <GatedButton
              variant="primary"
              onClick={() => setIsAssignOpen(true)}
              {...disabledProps("xhandler.manage_roles_domain")}
            >
              Asignar rol
            </GatedButton>
          </FlexItem>
        </Flex>
      </PageSection>
      <PageSection>
        {canManage ? (
          <DataView activeState={activeState}>
            <DataViewTable
              aria-label="Tabla de roles del dominio"
              columns={columns}
              rows={rows}
              bodyStates={bodyStates}
            />
          </DataView>
        ) : (
          <UnauthorizedState description="No tienes permiso para asignar roles en este dominio." />
        )}
      </PageSection>
      <AssignDomainRoleModal
        isOpen={isAssignOpen}
        domain={domain}
        held={held}
        onClose={() => setIsAssignOpen(false)}
      />
      <ConfirmActionModal
        isOpen={removeTarget !== null}
        title="¿Quitar el rol?"
        body={
          removeTarget
            ? `${removeTarget.kind === "group" ? `El grupo ${removeTarget.name}` : removeTarget.name} dejará de tener el rol ${removeTarget.role} en este dominio.`
            : ""
        }
        confirmLabel="Quitar"
        isConfirming={removeRole.isPending}
        onConfirm={() =>
          removeTarget &&
          removeRole.mutate(
            removeTarget.kind === "user"
              ? { role: removeTarget.role, users: [removeTarget.name] }
              : { role: removeTarget.role, groups: [removeTarget.name] },
            { onSuccess: () => setRemoveTarget(null) },
          )
        }
        onCancel={() => setRemoveTarget(null)}
      />
    </>
  );
};
