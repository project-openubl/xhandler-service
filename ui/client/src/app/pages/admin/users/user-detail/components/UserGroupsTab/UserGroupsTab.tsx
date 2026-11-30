import type React from "react";
import { useState } from "react";

import { Link } from "@tanstack/react-router";

import { Toolbar, ToolbarContent, ToolbarItem } from "@patternfly/react-core";
import { DataView, DataViewTable } from "@patternfly/react-data-view";
import { ActionsColumn } from "@patternfly/react-table";

import type { GroupRef, UserView } from "@app/client/xhandler";
import { ConfirmActionModal } from "@app/components/ConfirmActionModal";
import { dataViewBodyStates } from "@app/components/dataViewStates";
import { GatedButton } from "@app/components/GatedButton";
import { TableEmptyState } from "@app/components/TableEmptyState";
import { useGlobalPermissions } from "@app/hooks/useGlobalPermissions";
import { useNotifications } from "@app/hooks/useNotifications";
import { useGroupUserRemoveMutation } from "@app/queries/xhandler/groups";
import { getMutationErrorMessage } from "@app/utils/apiError";
import type { DataViewTh } from "@app/utils/dataViewTypes";

import { AddUserGroupModal } from "./AddUserGroupModal";

interface IUserGroupsTabProps {
  user: UserView;
}

/**
 * The user's groups, from the user itself (`groups`, unpaged: a user is in few groups), with add
 * and remove (`xhandler.change_group`).
 */
export const UserGroupsTab: React.FC<IUserGroupsTabProps> = ({ user }) => {
  const { addNotification } = useNotifications();
  const { disabledProps } = useGlobalPermissions();
  const gate = disabledProps("xhandler.change_group");
  const [isAddOpen, setIsAddOpen] = useState(false);
  const [removeTarget, setRemoveTarget] = useState<GroupRef | null>(null);

  const removeFromGroup = useGroupUserRemoveMutation({
    onSuccess: (_data, { username }) =>
      addNotification({
        variant: "success",
        title: `Se quitó a ${username} del grupo`,
      }),
    onError: (error) =>
      addNotification({
        variant: "danger",
        ...getMutationErrorMessage({
          error,
          fallback: "No se pudo quitar al usuario del grupo",
        }),
      }),
  });

  const columns: DataViewTh[] = [
    { cell: "Grupo", props: { width: 100 } },
    { cell: "", props: { screenReaderText: "Acciones" } },
  ];
  const rows = user.groups.map((group) => ({
    id: group.id,
    row: [
      {
        cell: (
          <Link
            to="/administracion/grupos/$groupId"
            params={{ groupId: group.id }}
          >
            {group.name}
          </Link>
        ),
        props: { modifier: "truncate" as const },
      },
      {
        cell: (
          <ActionsColumn
            items={[
              {
                title: "Quitar",
                onClick: () => setRemoveTarget(group),
                ...gate,
              },
            ]}
            popperProps={{ position: "right" }}
          />
        ),
        props: { isActionCell: true },
      },
    ],
  }));

  const { activeState, bodyStates } = dataViewBodyStates({
    columnCount: columns.length,
    isEmpty: rows.length === 0,
    emptyState: <TableEmptyState title="El usuario no está en ningún grupo" />,
  });

  return (
    <>
      <DataView activeState={activeState}>
        <Toolbar>
          <ToolbarContent>
            <ToolbarItem>
              <GatedButton
                variant="primary"
                onClick={() => setIsAddOpen(true)}
                {...gate}
              >
                Agregar a grupo
              </GatedButton>
            </ToolbarItem>
          </ToolbarContent>
        </Toolbar>
        <DataViewTable
          aria-label="Tabla de grupos del usuario"
          columns={columns}
          rows={rows}
          bodyStates={bodyStates}
        />
      </DataView>
      <AddUserGroupModal
        isOpen={isAddOpen}
        user={user}
        onClose={() => setIsAddOpen(false)}
      />
      <ConfirmActionModal
        isOpen={removeTarget !== null}
        title="¿Quitar del grupo?"
        body={`${user.username} dejará el grupo ${removeTarget?.name ?? ""} y los roles que el grupo le da.`}
        confirmLabel="Quitar"
        isConfirming={removeFromGroup.isPending}
        onConfirm={() =>
          removeTarget &&
          removeFromGroup.mutate(
            {
              groupId: removeTarget.id,
              userId: user.id,
              username: user.username,
            },
            { onSuccess: () => setRemoveTarget(null) },
          )
        }
        onCancel={() => setRemoveTarget(null)}
      />
    </>
  );
};
