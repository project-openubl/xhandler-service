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

import type { UserView } from "@app/client/xhandler";
import { dataViewBodyStates } from "@app/components/dataViewStates";
import { ListPagination } from "@app/components/ListPagination";
import { PageBulkSelect } from "@app/components/PageBulkSelect";
import { TableEmptyState } from "@app/components/TableEmptyState";
import { useDebouncedValue } from "@app/hooks/useDebouncedValue";
import { useNotifications } from "@app/hooks/useNotifications";
import { usePersistentState } from "@app/hooks/usePersistentState";
import {
  useGroupsListQuery,
  useUserGroupsAddMutation,
} from "@app/queries/xhandler/groups";
import { notifyBatchResult } from "@app/utils/batchNotify";
import type { DataViewTh } from "@app/utils/dataViewTypes";
import { estimateItemCount, toPageParams } from "@app/utils/listState";

import { ADD_USER_GROUP_STATE } from "./addUserGroupState";

type GroupRow = DataViewTrObject & { group: { id: string; name: string } };

interface IAddUserGroupModalInnerProps {
  user: UserView;
  onClose: () => void;
}

const AddUserGroupModalInner: React.FC<IAddUserGroupModalInnerProps> = ({
  user,
  onClose,
}) => {
  const { addNotification } = useNotifications();
  const [pagination, setPagination] = usePersistentState({
    ...ADD_USER_GROUP_STATE.pagination,
    storage: "state",
  });
  const [filters, setFilters] = usePersistentState({
    ...ADD_USER_GROUP_STATE.filters,
    storage: "state",
  });
  const toFirstPage = () => setPagination((prev) => ({ ...prev, page: 1 }));
  const clearAllFilters = () => {
    setFilters(ADD_USER_GROUP_STATE.filters.defaultValue);
    toFirstPage();
  };
  const debouncedNombre = useDebouncedValue({ value: filters.nombre.trim() });
  const { data, isLoading, error } = useGroupsListQuery({
    params: {
      ...toPageParams(pagination),
      name: debouncedNombre || undefined,
    },
  });
  const groups = data?.items ?? [];
  const memberOf = new Set(user.groups.map((group) => group.id));

  const addToGroups = useUserGroupsAddMutation({
    onSuccess: (result) =>
      notifyBatchResult({
        addNotification,
        result,
        noun: ["grupo", "grupos"],
        target: `al usuario ${user.username}`,
      }),
  });

  const columns: DataViewTh[] = [{ cell: "Grupo", props: { width: 100 } }];
  const rows: GroupRow[] = groups.map((group) => ({
    id: group.id,
    group: { id: group.id, name: group.name },
    row: [{ cell: group.name, props: { modifier: "truncate" as const } }],
  }));
  const selectableRows = rows.filter((row) => !memberOf.has(row.group.id));

  const selection = useDataViewSelection<GroupRow>({
    matchOption: (a, b) => a.id === b.id,
  });
  const selectedCount = selection.selected.length;

  const { activeState, bodyStates } = dataViewBodyStates({
    columnCount: columns.length,
    hasSelectionColumn: true,
    isLoading,
    error,
    isEmpty: rows.length === 0,
    emptyState: (
      <TableEmptyState
        title="No hay grupos"
        filteredTitle="Ningún grupo coincide con el filtro"
        isFiltered={!!filters.nombre.trim()}
        onClearFilters={clearAllFilters}
      />
    ),
  });

  const pager = (variant: PaginationVariant) => (
    <ListPagination
      variant={variant}
      itemCount={estimateItemCount({ pagination, pageSize: groups.length })}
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
      aria-labelledby="add-user-group-title"
    >
      <ModalHeader
        title="Agregar a grupo"
        labelId="add-user-group-title"
        description={`${user.username} recibe los roles de los grupos elegidos.`}
      />
      <ModalBody>
        <DataView
          activeState={activeState}
          selection={{
            ...selection,
            isSelectDisabled: (row: GroupRow) => memberOf.has(row.group.id),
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
                  filterId="nombre"
                  title="Grupo"
                  placeholder="Filtrar por nombre"
                />
              </DataViewFilters>
            }
            pagination={pager(PaginationVariant.top)}
          />
          <DataViewTable
            aria-label="Tabla de grupos para agregar"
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
            addToGroups.mutate(
              {
                username: user.username,
                groups: selection.selected.map((row) => row.group),
              },
              {
                onSuccess: ({ succeeded }) => succeeded.length > 0 && onClose(),
              },
            )
          }
          isDisabled={selectedCount === 0 || addToGroups.isPending}
          isLoading={addToGroups.isPending}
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

interface IAddUserGroupModalProps extends IAddUserGroupModalInnerProps {
  isOpen: boolean;
}

/** Mounted only while open, so its filter and selection reset on every open. */
export const AddUserGroupModal: React.FC<IAddUserGroupModalProps> = ({
  isOpen,
  ...props
}) => (isOpen ? <AddUserGroupModalInner {...props} /> : null);
