import type React from "react";

import {
  Button,
  Modal,
  ModalBody,
  ModalFooter,
  ModalHeader,
  PaginationVariant,
} from "@patternfly/react-core";
import {
  DataView,
  DataViewFilters,
  DataViewTable,
  DataViewTextFilter,
  DataViewToolbar,
  type DataViewTrObject,
  useDataViewSelection,
} from "@patternfly/react-data-view";

import type { GroupView } from "@app/client/xhandler";
import { dataViewBodyStates } from "@app/components/dataViewStates";
import { ListPagination } from "@app/components/ListPagination";
import { PageBulkSelect } from "@app/components/PageBulkSelect";
import { TableEmptyState } from "@app/components/TableEmptyState";
import { useDebouncedValue } from "@app/hooks/useDebouncedValue";
import { useNotifications } from "@app/hooks/useNotifications";
import { usePersistentState } from "@app/hooks/usePersistentState";
import { useGroupUsersAddMutation } from "@app/queries/xhandler/groups";
import { useUsersListQuery } from "@app/queries/xhandler/users";
import { notifyBatchResult } from "@app/utils/batchNotify";
import type { DataViewTh } from "@app/utils/dataViewTypes";
import { estimateItemCount, toPageParams } from "@app/utils/listState";

import { ADD_GROUP_USERS_STATE } from "./addGroupUsersState";

type UserRow = DataViewTrObject & { username: string; isMember: boolean };

interface IAddGroupUsersModalInnerProps {
  group: GroupView;
  onClose: () => void;
}

const AddGroupUsersModalInner: React.FC<IAddGroupUsersModalInnerProps> = ({
  group,
  onClose,
}) => {
  const { addNotification } = useNotifications();
  const [pagination, setPagination] = usePersistentState({
    ...ADD_GROUP_USERS_STATE.pagination,
    storage: "state",
  });
  const [filters, setFilters] = usePersistentState({
    ...ADD_GROUP_USERS_STATE.filters,
    storage: "state",
  });
  const toFirstPage = () => setPagination((prev) => ({ ...prev, page: 1 }));
  const clearAllFilters = () => {
    setFilters(ADD_GROUP_USERS_STATE.filters.defaultValue);
    toFirstPage();
  };
  const debouncedUsuario = useDebouncedValue({ value: filters.usuario.trim() });
  const debouncedCorreo = useDebouncedValue({ value: filters.correo.trim() });
  // Inactive users can't join a group (user_inactive): offer active ones only
  const { data, isLoading, error } = useUsersListQuery({
    params: {
      ...toPageParams(pagination),
      username: debouncedUsuario || undefined,
      email: debouncedCorreo || undefined,
      is_active: true,
    },
  });
  const users = data?.items ?? [];

  const addUsers = useGroupUsersAddMutation({
    onSuccess: (result) =>
      notifyBatchResult({
        addNotification,
        result,
        noun: ["usuario", "usuarios"],
        target: `al grupo ${group.name}`,
      }),
  });

  const columns: DataViewTh[] = [
    { cell: "Usuario", props: { width: 30 } },
    { cell: "Correo", props: { width: 40 } },
    { cell: "Nombre", props: { width: 30 } },
  ];
  const rows: UserRow[] = users.map((user) => ({
    id: user.id,
    username: user.username,
    isMember: user.groups.some((member) => member.id === group.id),
    row: [
      { cell: user.username, props: { modifier: "truncate" as const } },
      { cell: user.email || "-", props: { modifier: "truncate" as const } },
      {
        cell:
          [user.first_name, user.last_name].filter(Boolean).join(" ") || "-",
        props: { modifier: "truncate" as const },
      },
    ],
  }));
  const selectableRows = rows.filter((row) => !row.isMember);

  const selection = useDataViewSelection<UserRow>({
    matchOption: (a, b) => a.id === b.id,
  });
  const selectedCount = selection.selected.length;
  const isFiltered = !!filters.usuario.trim() || !!filters.correo.trim();

  const { activeState, bodyStates } = dataViewBodyStates({
    columnCount: columns.length,
    hasSelectionColumn: true,
    isLoading,
    error,
    isEmpty: rows.length === 0,
    emptyState: (
      <TableEmptyState
        title="No hay usuarios"
        filteredTitle="Ningún usuario coincide con los filtros"
        isFiltered={isFiltered}
        onClearFilters={clearAllFilters}
      />
    ),
  });

  const pager = (variant: PaginationVariant) => (
    <ListPagination
      variant={variant}
      itemCount={estimateItemCount({ pagination, pageSize: users.length })}
      isCountEstimated
      pagination={pagination}
      onPaginationChange={setPagination}
    />
  );

  return (
    <Modal
      isOpen
      onClose={onClose}
      variant="medium"
      aria-labelledby="add-group-users-title"
    >
      <ModalHeader
        title="Agregar usuarios"
        labelId="add-group-users-title"
        description={`Los usuarios elegidos reciben los roles del grupo ${group.name}.`}
      />
      <ModalBody>
        <DataView
          activeState={activeState}
          selection={{
            ...selection,
            isSelectDisabled: (row: UserRow) => row.isMember,
          }}
        >
          <DataViewToolbar
            clearAllFilters={clearAllFilters}
            bulkSelect={
              <PageBulkSelect pageRows={selectableRows} selection={selection} />
            }
            filters={
              <DataViewFilters
                values={filters}
                onChange={(_key, next) => {
                  setFilters((prev) => ({ ...prev, ...next }));
                  toFirstPage();
                }}
              >
                <DataViewTextFilter
                  filterId="usuario"
                  title="Usuario"
                  placeholder="Filtrar por usuario"
                />
                <DataViewTextFilter
                  filterId="correo"
                  title="Correo"
                  placeholder="Correo exacto"
                />
              </DataViewFilters>
            }
            pagination={pager(PaginationVariant.top)}
          />
          <DataViewTable
            aria-label="Tabla de usuarios para agregar"
            columns={columns}
            rows={rows}
            bodyStates={bodyStates}
          />
          <DataViewToolbar pagination={pager(PaginationVariant.bottom)} />
        </DataView>
      </ModalBody>
      <ModalFooter>
        <Button
          variant="primary"
          onClick={() =>
            addUsers.mutate(
              {
                groupId: group.id,
                usernames: selection.selected.map((row) => row.username),
              },
              {
                onSuccess: ({ succeeded }) => succeeded.length > 0 && onClose(),
              },
            )
          }
          isDisabled={selectedCount === 0 || addUsers.isPending}
          isLoading={addUsers.isPending}
        >
          {selectedCount > 0 ? `Agregar (${selectedCount})` : "Agregar"}
        </Button>
        <Button variant="link" onClick={onClose}>
          Cancelar
        </Button>
      </ModalFooter>
    </Modal>
  );
};

interface IAddGroupUsersModalProps extends IAddGroupUsersModalInnerProps {
  isOpen: boolean;
}

/**
 * Picks users to add to the group (`xhandler.view_user` to list them, `xhandler.change_group`
 * to add). Mounted only while open, so its filters and selection reset on every open.
 */
export const AddGroupUsersModal: React.FC<IAddGroupUsersModalProps> = ({
  isOpen,
  ...props
}) => (isOpen ? <AddGroupUsersModalInner {...props} /> : null);
