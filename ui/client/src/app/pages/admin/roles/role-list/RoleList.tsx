import type React from "react";
import { useState } from "react";

import {
  Content,
  ContentVariants,
  Label,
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
import { ActionsColumn, type IAction } from "@patternfly/react-table";

import type { RoleView } from "@app/client/xhandler";
import { ClearFiltersButton } from "@app/components/ClearFiltersButton";
import { ConfirmActionModal } from "@app/components/ConfirmActionModal";
import { dataViewBodyStates } from "@app/components/dataViewStates";
import { DocumentTitle } from "@app/components/DocumentTitle";
import { GatedButton } from "@app/components/GatedButton";
import { IamGate } from "@app/components/IamGate";
import { ListPagination } from "@app/components/ListPagination";
import { SingleSelectFilter } from "@app/components/SingleSelectFilter";
import { TableEmptyState } from "@app/components/TableEmptyState";
import { useDebouncedValue } from "@app/hooks/useDebouncedValue";
import { useGlobalPermissions } from "@app/hooks/useGlobalPermissions";
import { useNotifications } from "@app/hooks/useNotifications";
import { usePersistentState } from "@app/hooks/usePersistentState";
import {
  useRoleDeleteMutation,
  useRolesListQuery,
} from "@app/queries/xhandler/roles";
import { getMutationErrorMessage } from "@app/utils/apiError";
import type { DataViewTh } from "@app/utils/dataViewTypes";
import { estimateItemCount, toPageParams } from "@app/utils/listState";

import { RoleModal } from "./components/RoleModal";
import { ROLE_LIST_STATE } from "./roleListState";

const LOCKED_OPTIONS = [
  { value: "si", label: "Bloqueados" },
  { value: "no", label: "Propios" },
];

/** Why a locked role's actions are disabled. */
const LOCKED_TOOLTIP = {
  isAriaDisabled: true,
  tooltipProps: {
    content: "Los roles bloqueados vienen con xhandler y no se cambian.",
  },
};

/** The roles: xhandler's locked ones and the platform's own (ADR 0017). */
export const RoleList: React.FC = () => (
  <IamGate
    permission="xhandler.view_role"
    description="No tienes permiso para ver roles."
  >
    <RoleListContent />
  </IamGate>
);

type RoleModalState = { role?: RoleView } | null;

const RoleListContent: React.FC = () => {
  const { addNotification } = useNotifications();
  const { can, disabledProps } = useGlobalPermissions();
  const [modal, setModal] = useState<RoleModalState>(null);
  const [deleteTarget, setDeleteTarget] = useState<RoleView | null>(null);

  const [pagination, setPagination] = usePersistentState({
    ...ROLE_LIST_STATE.pagination,
    storage: "url",
  });
  const [filters, setFilters] = usePersistentState({
    ...ROLE_LIST_STATE.filters,
    storage: "url",
  });
  const toFirstPage = () => setPagination((prev) => ({ ...prev, page: 1 }));
  const clearAllFilters = () => {
    setFilters(ROLE_LIST_STATE.filters.defaultValue);
    toFirstPage();
  };
  const debouncedNombre = useDebouncedValue({ value: filters.nombre.trim() });
  const bloqueado = filters.bloqueado[0];

  const { data, isLoading, error } = useRolesListQuery({
    params: {
      ...toPageParams(pagination),
      name: debouncedNombre || undefined,
      locked: bloqueado ? bloqueado === "si" : undefined,
    },
  });
  const roles = data?.items ?? [];

  const deleteRole = useRoleDeleteMutation({
    onSuccess: (_data, role) =>
      addNotification({
        variant: "success",
        title: `Se eliminó el rol ${role.name}`,
      }),
    onError: (error, role) =>
      addNotification({
        variant: "danger",
        ...getMutationErrorMessage({
          error,
          fallback: `No se pudo eliminar el rol ${role.name}`,
        }),
      }),
  });

  /** The permission first, then the lock. */
  const gate = ({
    role,
    permission,
  }: {
    role: RoleView;
    permission: "xhandler.change_role" | "xhandler.delete_role";
  }) =>
    !can(permission)
      ? disabledProps(permission)
      : role.locked
        ? LOCKED_TOOLTIP
        : {};

  const actionsFor = (role: RoleView): IAction[] => [
    {
      title: "Editar",
      onClick: () => setModal({ role }),
      ...gate({ role, permission: "xhandler.change_role" }),
    },
    {
      title: "Eliminar",
      onClick: () => setDeleteTarget(role),
      ...gate({ role, permission: "xhandler.delete_role" }),
    },
  ];

  const columns: DataViewTh[] = [
    { cell: "Nombre", props: { width: 30 } },
    { cell: "Descripción", props: { width: 45 } },
    { cell: "Permisos", props: { width: 10 } },
    { cell: "Tipo", props: { width: 15 } },
    { cell: "", props: { screenReaderText: "Acciones" } },
  ];

  const rows = roles.map((role) => ({
    id: role.id,
    row: [
      { cell: role.name, props: { modifier: "truncate" as const } },
      {
        cell: role.description || "-",
        props: { modifier: "truncate" as const },
      },
      { cell: String(role.permissions.length) },
      {
        cell: role.locked ? (
          <Label isCompact color="grey">
            Bloqueado
          </Label>
        ) : (
          <Label isCompact color="blue">
            Propio
          </Label>
        ),
      },
      {
        cell: (
          <ActionsColumn
            items={actionsFor(role)}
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
      itemCount={estimateItemCount({ pagination, pageSize: roles.length })}
      isCountEstimated
      pagination={pagination}
      onPaginationChange={setPagination}
    />
  );

  const isFiltered = !!filters.nombre.trim() || !!bloqueado;
  const { activeState, bodyStates } = dataViewBodyStates({
    columnCount: columns.length,
    isLoading,
    error,
    isEmpty: rows.length === 0,
    emptyState: (
      <TableEmptyState
        title={pagination.page > 1 ? "No hay más roles" : "No hay roles"}
        filteredTitle="Ningún rol coincide con los filtros"
        isFiltered={isFiltered}
        onClearFilters={clearAllFilters}
      />
    ),
  });

  return (
    <>
      <DocumentTitle title="Roles" />
      <PageSection>
        <Content component={ContentVariants.h1}>Roles</Content>
        <Content component={ContentVariants.p}>
          Un rol reúne permisos. Los bloqueados vienen con xhandler
          (propietario, administrador, operador y lector de un dominio;
          administrador y lector de usuarios y grupos); los propios se crean
          aquí.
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
                <SingleSelectFilter
                  filterId="bloqueado"
                  title="Tipo"
                  placeholder="Filtrar por tipo"
                  options={LOCKED_OPTIONS}
                />
              </DataViewFilters>
            }
            actions={
              <GatedButton
                variant="primary"
                onClick={() => setModal({})}
                {...disabledProps("xhandler.add_role")}
              >
                Nuevo rol
              </GatedButton>
            }
            pagination={pager(PaginationVariant.top)}
          />
          <DataViewTable
            aria-label="Tabla de roles"
            columns={columns}
            rows={rows}
            bodyStates={bodyStates}
          />
          <DataViewToolbar pagination={pager(PaginationVariant.bottom)} />
        </DataView>
      </PageSection>
      <RoleModal
        isOpen={modal !== null}
        role={modal?.role}
        onClose={() => setModal(null)}
      />
      <ConfirmActionModal
        isOpen={deleteTarget !== null}
        title="¿Eliminar el rol?"
        body={`Se quitan también sus asignaciones: quienes tenían ${deleteTarget?.name ?? "el rol"} pierden sus permisos. No se puede deshacer.`}
        confirmLabel="Eliminar"
        confirmVariant="danger"
        isConfirming={deleteRole.isPending}
        onConfirm={() =>
          deleteTarget &&
          deleteRole.mutate(deleteTarget, {
            onSuccess: () => setDeleteTarget(null),
          })
        }
        onCancel={() => setDeleteTarget(null)}
      />
    </>
  );
};
