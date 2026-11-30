import type React from "react";
import { useState } from "react";

import { Link } from "@tanstack/react-router";

import { PaginationVariant } from "@patternfly/react-core";
import {
  DataView,
  DataViewTable,
  DataViewToolbar,
} from "@patternfly/react-data-view";
import { ActionsColumn } from "@patternfly/react-table";

import type { GroupUserView, GroupView } from "@app/client/xhandler";
import { ConfirmActionModal } from "@app/components/ConfirmActionModal";
import { dataViewBodyStates } from "@app/components/dataViewStates";
import { GatedButton } from "@app/components/GatedButton";
import { ListPagination } from "@app/components/ListPagination";
import { TableEmptyState } from "@app/components/TableEmptyState";
import { useGlobalPermissions } from "@app/hooks/useGlobalPermissions";
import { useNotifications } from "@app/hooks/useNotifications";
import { usePersistentState } from "@app/hooks/usePersistentState";
import {
  useGroupUserRemoveMutation,
  useGroupUsersListQuery,
} from "@app/queries/xhandler/groups";
import { getMutationErrorMessage } from "@app/utils/apiError";
import type { DataViewTh } from "@app/utils/dataViewTypes";
import {
  estimateItemCount,
  PAGINATION_LIST_STATE,
  toPageParams,
} from "@app/utils/listState";

import { AddGroupUserModal } from "./AddGroupUserModal";
import { AddGroupUsersModal } from "./AddGroupUsersModal";

interface IGroupUsersTabProps {
  group: GroupView;
}

/**
 * The group's users, paged, with add and remove (`xhandler.change_group`). Adding picks from the
 * users list for those who may see it (`xhandler.view_user`), else takes an exact username.
 */
export const GroupUsersTab: React.FC<IGroupUsersTabProps> = ({ group }) => {
  const { addNotification } = useNotifications();
  const { can, disabledProps } = useGlobalPermissions();
  const gate = disabledProps("xhandler.change_group");
  const [isAddOpen, setIsAddOpen] = useState(false);
  // Only those who may see users get a link to them and pick them from a list
  const canViewUsers = can("xhandler.view_user");
  const [removeTarget, setRemoveTarget] = useState<GroupUserView | null>(null);

  const [pagination, setPagination] = usePersistentState({
    ...PAGINATION_LIST_STATE.pagination,
    storage: "url",
  });
  const { data, isLoading, error } = useGroupUsersListQuery({
    groupId: group.id,
    params: toPageParams(pagination),
  });
  const users = data?.items ?? [];

  const removeUser = useGroupUserRemoveMutation({
    onSuccess: (_data, { username }) =>
      addNotification({
        variant: "success",
        title: `Se quitó a ${username} del grupo ${group.name}`,
      }),
    onError: (error, { username }) =>
      addNotification({
        variant: "danger",
        ...getMutationErrorMessage({
          error,
          fallback: `No se pudo quitar a ${username} del grupo`,
        }),
      }),
  });

  const columns: DataViewTh[] = [
    { cell: "Usuario", props: { width: 50 } },
    { cell: "Correo", props: { width: 50 } },
    { cell: "", props: { screenReaderText: "Acciones" } },
  ];
  const rows = users.map((user) => ({
    id: user.id,
    row: [
      {
        cell: canViewUsers ? (
          <Link
            to="/administracion/usuarios/$userId"
            params={{ userId: user.id }}
          >
            {user.username}
          </Link>
        ) : (
          user.username
        ),
        props: { modifier: "truncate" as const },
      },
      { cell: user.email || "-", props: { modifier: "truncate" as const } },
      {
        cell: (
          <ActionsColumn
            items={[
              {
                title: "Quitar",
                onClick: () => setRemoveTarget(user),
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

  const pager = (variant: PaginationVariant) => (
    <ListPagination
      variant={variant}
      itemCount={estimateItemCount({ pagination, pageSize: users.length })}
      isCountEstimated
      pagination={pagination}
      onPaginationChange={setPagination}
    />
  );

  const { activeState, bodyStates } = dataViewBodyStates({
    columnCount: columns.length,
    isLoading,
    error,
    isEmpty: rows.length === 0,
    emptyState: (
      <TableEmptyState
        title={
          pagination.page > 1
            ? "No hay más usuarios"
            : "El grupo no tiene usuarios"
        }
      />
    ),
  });

  return (
    <>
      <DataView activeState={activeState}>
        <DataViewToolbar
          actions={
            <GatedButton
              variant="primary"
              onClick={() => setIsAddOpen(true)}
              {...gate}
            >
              {canViewUsers ? "Agregar usuarios" : "Agregar usuario"}
            </GatedButton>
          }
          pagination={pager(PaginationVariant.top)}
        />
        <DataViewTable
          aria-label="Tabla de usuarios del grupo"
          columns={columns}
          rows={rows}
          bodyStates={bodyStates}
        />
        <DataViewToolbar pagination={pager(PaginationVariant.bottom)} />
      </DataView>
      {canViewUsers ? (
        <AddGroupUsersModal
          isOpen={isAddOpen}
          group={group}
          onClose={() => setIsAddOpen(false)}
        />
      ) : (
        <AddGroupUserModal
          isOpen={isAddOpen}
          group={group}
          onClose={() => setIsAddOpen(false)}
        />
      )}
      <ConfirmActionModal
        isOpen={removeTarget !== null}
        title="¿Quitar del grupo?"
        body={`${removeTarget?.username ?? "El usuario"} dejará el grupo ${group.name} y los roles que el grupo le da.`}
        confirmLabel="Quitar"
        isConfirming={removeUser.isPending}
        onConfirm={() =>
          removeTarget &&
          removeUser.mutate(
            {
              groupId: group.id,
              userId: removeTarget.id,
              username: removeTarget.username,
            },
            { onSuccess: () => setRemoveTarget(null) },
          )
        }
        onCancel={() => setRemoveTarget(null)}
      />
    </>
  );
};
