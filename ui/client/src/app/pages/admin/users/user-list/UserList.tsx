import type React from "react";
import { useState } from "react";

import { Link } from "@tanstack/react-router";
import dayjs from "dayjs";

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
import { ActionsColumn } from "@patternfly/react-table";

import type { UserView } from "@app/client/xhandler";
import { ClearFiltersButton } from "@app/components/ClearFiltersButton";
import { ConfirmActionModal } from "@app/components/ConfirmActionModal";
import { dataViewBodyStates } from "@app/components/dataViewStates";
import { DocumentTitle } from "@app/components/DocumentTitle";
import { IamGate } from "@app/components/IamGate";
import { ListPagination } from "@app/components/ListPagination";
import { TableEmptyState } from "@app/components/TableEmptyState";
import { RENDER_DATE_FORMAT } from "@app/constants";
import { useDebouncedValue } from "@app/hooks/useDebouncedValue";
import { useGlobalPermissions } from "@app/hooks/useGlobalPermissions";
import { useNotifications } from "@app/hooks/useNotifications";
import { usePersistentState } from "@app/hooks/usePersistentState";
import {
  useUserActiveMutation,
  useUsersListQuery,
} from "@app/queries/xhandler/users";
import { getMutationErrorMessage } from "@app/utils/apiError";
import type { DataViewTh } from "@app/utils/dataViewTypes";
import { estimateItemCount, toPageParams } from "@app/utils/listState";

import { USER_LIST_STATE } from "./userListState";

/** Users mirrored from Keycloak, searchable, with activation (ADR 0017). */
export const UserList: React.FC = () => (
  <IamGate
    permission="xhandler.view_user"
    description="No tienes permiso para ver usuarios."
  >
    <UserListContent />
  </IamGate>
);

const UserListContent: React.FC = () => {
  const { addNotification } = useNotifications();
  const { disabledProps } = useGlobalPermissions();
  const [deactivateTarget, setDeactivateTarget] = useState<UserView | null>(
    null,
  );

  const [pagination, setPagination] = usePersistentState({
    ...USER_LIST_STATE.pagination,
    storage: "url",
  });
  const [filters, setFilters] = usePersistentState({
    ...USER_LIST_STATE.filters,
    storage: "url",
  });
  const toFirstPage = () => setPagination((prev) => ({ ...prev, page: 1 }));
  const clearAllFilters = () => {
    setFilters(USER_LIST_STATE.filters.defaultValue);
    toFirstPage();
  };
  const debouncedUsuario = useDebouncedValue({ value: filters.usuario.trim() });
  const debouncedCorreo = useDebouncedValue({ value: filters.correo.trim() });

  const { data, isLoading, error } = useUsersListQuery({
    params: {
      ...toPageParams(pagination),
      username: debouncedUsuario || undefined,
      email: debouncedCorreo || undefined,
    },
  });
  const users = data?.items ?? [];

  const setActive = useUserActiveMutation({
    onSuccess: (user) =>
      addNotification({
        variant: "success",
        title: user.is_active
          ? `Se activó a ${user.username}`
          : `Se desactivó a ${user.username}`,
      }),
    onError: (error, { user, isActive }) =>
      addNotification({
        variant: "danger",
        ...getMutationErrorMessage({
          error,
          fallback: isActive
            ? `No se pudo activar a ${user.username}`
            : `No se pudo desactivar a ${user.username}`,
        }),
      }),
  });

  const columns: DataViewTh[] = [
    { cell: "Usuario", props: { width: 20 } },
    { cell: "Nombre", props: { width: 20 } },
    { cell: "Correo", props: { width: 25 } },
    { cell: "Estado", props: { width: 10 } },
    { cell: "Grupos", props: { width: 10 } },
    { cell: "Fecha de alta", props: { width: 15 } },
    { cell: "", props: { screenReaderText: "Acciones" } },
  ];

  const rows = users.map((user) => ({
    id: user.id,
    row: [
      {
        cell: (
          <Link
            to="/administracion/usuarios/$userId"
            params={{ userId: user.id }}
          >
            {user.username}
          </Link>
        ),
        props: { modifier: "truncate" as const },
      },
      {
        cell:
          [user.first_name, user.last_name].filter(Boolean).join(" ") || "-",
        props: { modifier: "truncate" as const },
      },
      { cell: user.email || "-", props: { modifier: "truncate" as const } },
      {
        cell: user.is_active ? (
          <Label isCompact color="green">
            Activo
          </Label>
        ) : (
          <Label isCompact color="grey">
            Inactivo
          </Label>
        ),
      },
      { cell: String(user.groups.length) },
      { cell: dayjs(user.date_joined).format(RENDER_DATE_FORMAT) },
      {
        cell: (
          <ActionsColumn
            items={[
              user.is_active
                ? {
                    title: "Desactivar",
                    onClick: () => setDeactivateTarget(user),
                    ...disabledProps("xhandler.change_user"),
                  }
                : {
                    title: "Activar",
                    onClick: () => setActive.mutate({ user, isActive: true }),
                    ...disabledProps("xhandler.change_user"),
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

  const isFiltered = !!(filters.usuario.trim() || filters.correo.trim());
  const { activeState, bodyStates } = dataViewBodyStates({
    columnCount: columns.length,
    isLoading,
    error,
    isEmpty: rows.length === 0,
    emptyState: (
      <TableEmptyState
        title={
          pagination.page > 1 ? "No hay más usuarios" : "Aún no hay usuarios"
        }
        filteredTitle="Ningún usuario coincide con los filtros"
        isFiltered={isFiltered}
        onClearFilters={clearAllFilters}
      />
    ),
  });

  return (
    <>
      <DocumentTitle title="Usuarios" />
      <PageSection>
        <Content component={ContentVariants.h1}>Usuarios</Content>
        <Content component={ContentVariants.p}>
          Los usuarios se crean en Keycloak; aparecen aquí al iniciar sesión por
          primera vez. Aquí se activan o desactivan, se agregan a grupos y
          reciben roles.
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
            aria-label="Tabla de usuarios"
            columns={columns}
            rows={rows}
            bodyStates={bodyStates}
          />
          <DataViewToolbar pagination={pager(PaginationVariant.bottom)} />
        </DataView>
      </PageSection>
      <ConfirmActionModal
        isOpen={deactivateTarget !== null}
        title="¿Desactivar al usuario?"
        body={`${deactivateTarget?.username ?? "El usuario"} no podrá usar xhandler hasta que lo actives de nuevo; conserva sus grupos y roles.`}
        confirmLabel="Desactivar"
        isConfirming={setActive.isPending}
        onConfirm={() =>
          deactivateTarget &&
          setActive.mutate(
            { user: deactivateTarget, isActive: false },
            { onSuccess: () => setDeactivateTarget(null) },
          )
        }
        onCancel={() => setDeactivateTarget(null)}
      />
    </>
  );
};
