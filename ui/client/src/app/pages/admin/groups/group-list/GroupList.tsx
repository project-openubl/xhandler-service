import type React from "react";
import { useState } from "react";

import { Link } from "@tanstack/react-router";
import dayjs from "dayjs";

import {
  Content,
  ContentVariants,
  PageSection,
  PaginationVariant,
} from "@patternfly/react-core";
import {
  DataView,
  DataViewFilters,
  DataViewTable,
  DataViewTextFilter,
  DataViewToolbar,
} from "@patternfly/react-data-view";
import { ActionsColumn } from "@patternfly/react-table";

import type { GroupView } from "@app/client/xhandler";
import { ClearFiltersButton } from "@app/components/ClearFiltersButton";
import { ConfirmActionModal } from "@app/components/ConfirmActionModal";
import { dataViewBodyStates } from "@app/components/dataViewStates";
import { DocumentTitle } from "@app/components/DocumentTitle";
import { GatedButton } from "@app/components/GatedButton";
import { GroupModal } from "@app/components/GroupModal";
import { IamGate } from "@app/components/IamGate";
import { ListPagination } from "@app/components/ListPagination";
import { TableEmptyState } from "@app/components/TableEmptyState";
import { RENDER_DATE_FORMAT } from "@app/constants";
import { useDebouncedValue } from "@app/hooks/useDebouncedValue";
import { useGlobalPermissions } from "@app/hooks/useGlobalPermissions";
import { useNotifications } from "@app/hooks/useNotifications";
import { usePersistentState } from "@app/hooks/usePersistentState";
import {
  useGroupDeleteMutation,
  useGroupsListQuery,
} from "@app/queries/xhandler/groups";
import { getMutationErrorMessage } from "@app/utils/apiError";
import type { DataViewTh } from "@app/utils/dataViewTypes";
import { estimateItemCount, toPageParams } from "@app/utils/listState";

import { GROUP_LIST_STATE } from "./groupListState";

/** Groups of users, which receive roles as their users would (ADR 0017). */
export const GroupList: React.FC = () => (
  <IamGate
    permission="xhandler.view_group"
    description="No tienes permiso para ver grupos."
  >
    <GroupListContent />
  </IamGate>
);

type GroupModalState = { group?: GroupView } | null;

const GroupListContent: React.FC = () => {
  const { addNotification } = useNotifications();
  const { disabledProps } = useGlobalPermissions();
  const [modal, setModal] = useState<GroupModalState>(null);
  const [deleteTarget, setDeleteTarget] = useState<GroupView | null>(null);

  const [pagination, setPagination] = usePersistentState({
    ...GROUP_LIST_STATE.pagination,
    storage: "url",
  });
  const [filters, setFilters] = usePersistentState({
    ...GROUP_LIST_STATE.filters,
    storage: "url",
  });
  const toFirstPage = () => setPagination((prev) => ({ ...prev, page: 1 }));
  const clearAllFilters = () => {
    setFilters(GROUP_LIST_STATE.filters.defaultValue);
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

  const deleteGroup = useGroupDeleteMutation({
    onSuccess: (_data, group) =>
      addNotification({
        variant: "success",
        title: `Se eliminó el grupo ${group.name}`,
      }),
    onError: (error, group) =>
      addNotification({
        variant: "danger",
        ...getMutationErrorMessage({
          error,
          fallback: `No se pudo eliminar el grupo ${group.name}`,
        }),
      }),
  });

  const columns: DataViewTh[] = [
    { cell: "Nombre", props: { width: 70 } },
    { cell: "Creado", props: { width: 30 } },
    { cell: "", props: { screenReaderText: "Acciones" } },
  ];

  const rows = groups.map((group) => ({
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
      { cell: dayjs(group.created_at).format(RENDER_DATE_FORMAT) },
      {
        cell: (
          <ActionsColumn
            items={[
              {
                title: "Renombrar",
                onClick: () => setModal({ group }),
                ...disabledProps("xhandler.change_group"),
              },
              {
                title: "Eliminar",
                onClick: () => setDeleteTarget(group),
                ...disabledProps("xhandler.delete_group"),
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
      itemCount={estimateItemCount({ pagination, pageSize: groups.length })}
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
        title={pagination.page > 1 ? "No hay más grupos" : "Aún no hay grupos"}
        filteredTitle="Ningún grupo coincide con el filtro"
        isFiltered={!!filters.nombre.trim()}
        onClearFilters={clearAllFilters}
      />
    ),
  });

  return (
    <>
      <DocumentTitle title="Grupos" />
      <PageSection>
        <Content component={ContentVariants.h1}>Grupos</Content>
        <Content component={ContentVariants.p}>
          Los roles de un grupo valen para todos sus usuarios.
        </Content>
      </PageSection>
      <PageSection>
        <DataView activeState={activeState}>
          <DataViewToolbar
            clearAllFilters={clearAllFilters}
            customLabelGroupContent={
              <ClearFiltersButton onClick={clearAllFilters} />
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
                  title="Nombre"
                  placeholder="Filtrar por nombre"
                />
              </DataViewFilters>
            }
            actions={
              <GatedButton
                variant="primary"
                onClick={() => setModal({})}
                {...disabledProps("xhandler.add_group")}
              >
                Nuevo grupo
              </GatedButton>
            }
            pagination={pager(PaginationVariant.top)}
          />
          <DataViewTable
            aria-label="Tabla de grupos"
            columns={columns}
            rows={rows}
            bodyStates={bodyStates}
          />
          <DataViewToolbar pagination={pager(PaginationVariant.bottom)} />
        </DataView>
      </PageSection>
      <GroupModal
        isOpen={modal !== null}
        group={modal?.group}
        onClose={() => setModal(null)}
      />
      <ConfirmActionModal
        isOpen={deleteTarget !== null}
        title="¿Eliminar el grupo?"
        body={`Sus usuarios pierden los roles que les daba ${deleteTarget?.name ?? "el grupo"}. No se puede deshacer.`}
        confirmLabel="Eliminar"
        confirmVariant="danger"
        isConfirming={deleteGroup.isPending}
        onConfirm={() =>
          deleteTarget &&
          deleteGroup.mutate(deleteTarget, {
            onSuccess: () => setDeleteTarget(null),
          })
        }
        onCancel={() => setDeleteTarget(null)}
      />
    </>
  );
};
