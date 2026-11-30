import type React from "react";
import { useState } from "react";

import { Link } from "@tanstack/react-router";

import {
  Content,
  ContentVariants,
  EmptyState,
  EmptyStateBody,
  Flex,
  FlexItem,
  Label,
  PageSection,
  PaginationVariant,
  Spinner,
} from "@patternfly/react-core";
import {
  DataView,
  DataViewFilters,
  DataViewTable,
  DataViewTextFilter,
  DataViewToolbar,
} from "@patternfly/react-data-view";
import CubesIcon from "@patternfly/react-icons/dist/esm/icons/cubes-icon";
import { ActionsColumn } from "@patternfly/react-table";

import type { Domain } from "@app/client/xhandler";
import { ClearFiltersButton } from "@app/components/ClearFiltersButton";
import { ConfirmActionModal } from "@app/components/ConfirmActionModal";
import { dataViewBodyStates } from "@app/components/dataViewStates";
import { DocumentTitle } from "@app/components/DocumentTitle";
import { GatedButton } from "@app/components/GatedButton";
import { ListPagination } from "@app/components/ListPagination";
import { TableEmptyState } from "@app/components/TableEmptyState";
import { DEFAULT_DOMAIN } from "@app/constants";
import { useDebouncedValue } from "@app/hooks/useDebouncedValue";
import { domainDeniedProps } from "@app/hooks/useDomainPermissions";
import { useDomainsEnabled } from "@app/hooks/useDomainsEnabled";
import { useGlobalPermissions } from "@app/hooks/useGlobalPermissions";
import { useNotifications } from "@app/hooks/useNotifications";
import { usePersistentState } from "@app/hooks/usePersistentState";
import {
  isDomainDeleting,
  useDomainDeleteMutation,
  useDomainsListQuery,
} from "@app/queries/xhandler/domains";
import { useLastDomainStore } from "@app/stores/useLastDomainStore";
import { getMutationErrorMessage } from "@app/utils/apiError";
import type { DataViewTh } from "@app/utils/dataViewTypes";
import { estimateItemCount, toPageParams } from "@app/utils/listState";

import { CreateDomainModal } from "./components/CreateDomainModal";
import { DOMAIN_LIST_STATE } from "./domainListState";

/**
 * Dominios, mounted only with domains enabled (as pulp-ui-2's DomainsGuard), so its queries don't
 * run otherwise: with domains disabled everything is the default domain's.
 */
export const DomainList: React.FC = () => {
  const domainsEnabled = useDomainsEnabled();
  if (!domainsEnabled) {
    return (
      <>
        <DocumentTitle title="Dominios" />
        <PageSection>
          <EmptyState
            titleText="Los dominios están desactivados"
            headingLevel="h1"
            icon={CubesIcon}
          >
            <EmptyStateBody>
              Esta instalación trabaja con un solo dominio, el predeterminado (
              {DEFAULT_DOMAIN}): sus empresas y comprobantes están en{" "}
              <Link
                to="/dominios/$domain/empresas"
                params={{ domain: DEFAULT_DOMAIN }}
              >
                Empresas
              </Link>
              .
            </EmptyStateBody>
          </EmptyState>
        </PageSection>
      </>
    );
  }
  return <DomainTable />;
};

/**
 * The domains the user belongs to, the top of domain → company (ADR 0002), paged and filtered by
 * name as pulpcore's list. Whoever holds `xhandler.add_domain` creates them here (ADR 0011).
 */
const DomainTable: React.FC = () => {
  const [isCreateOpen, setIsCreateOpen] = useState(false);
  const [deleteTarget, setDeleteTarget] = useState<Domain | null>(null);
  const { addNotification } = useNotifications();
  const { disabledProps } = useGlobalPermissions();

  const [pagination, setPagination] = usePersistentState({
    ...DOMAIN_LIST_STATE.pagination,
    storage: "url",
  });
  const [filters, setFilters] = usePersistentState({
    ...DOMAIN_LIST_STATE.filters,
    storage: "url",
  });
  const toFirstPage = () => setPagination((prev) => ({ ...prev, page: 1 }));
  const clearAllFilters = () => {
    setFilters(DOMAIN_LIST_STATE.filters.defaultValue);
    toFirstPage();
  };
  const debouncedNombre = useDebouncedValue({ value: filters.nombre.trim() });
  const {
    data: page,
    isLoading,
    error,
  } = useDomainsListQuery({
    params: {
      ...toPageParams(pagination),
      ordering: "name",
      name__icontains: debouncedNombre || undefined,
    },
  });
  const data = page?.items ?? [];

  const deleteDomain = useDomainDeleteMutation({
    onSuccess: (_data, deleted) => {
      addNotification({
        variant: "info",
        title: `Se está eliminando el dominio ${deleted.name ?? ""}`.trim(),
      });
      const lastDomain = useLastDomainStore.getState();
      if (lastDomain.lastDomain === deleted.name) {
        lastDomain.reset();
      }
    },
    onError: (error, deleted) =>
      addNotification({
        variant: "danger",
        ...getMutationErrorMessage({
          error,
          fallback:
            `No se pudo eliminar el dominio ${deleted.name ?? ""}`.trim(),
        }),
      }),
  });

  // A Status column only while a domain is being deleted, as pulp-ui-2's task status
  const hasDeleting = data.some(isDomainDeleting);
  const columns: DataViewTh[] = [
    { cell: "Dominio", props: { width: 30 } },
    {
      cell: "Descripción",
      props: { width: hasDeleting ? (35 as const) : (50 as const) },
    },
    { cell: "Mis permisos", props: { width: 20 } },
    ...(hasDeleting ? [{ cell: "Estado", props: { width: 15 as const } }] : []),
    { cell: "" },
  ];

  const rows = data.map((domain) => ({
    id: domain.id ?? domain.name ?? "",
    row: [
      {
        cell:
          domain.name && !isDomainDeleting(domain) ? (
            <Link
              to="/dominios/$domain/empresas"
              params={{ domain: domain.name }}
            >
              {domain.name}
            </Link>
          ) : (
            // A deleting domain's pages are gone: its name, without a link
            domain.name || "-"
          ),
        props: { modifier: "truncate" as const },
      },
      {
        cell: domain.description || "-",
        props: { modifier: "truncate" as const },
      },
      {
        cell: String(domain.permissions?.length ?? 0),
      },
      ...(hasDeleting
        ? [
            {
              cell: isDomainDeleting(domain) ? (
                <Label
                  color="orange"
                  isCompact
                  icon={<Spinner size="sm" aria-label="Eliminando" />}
                >
                  Eliminando…
                </Label>
              ) : (
                "Activo"
              ),
            },
          ]
        : []),
      {
        cell: (
          <ActionsColumn
            items={[
              {
                title: "Eliminar",
                onClick: () => setDeleteTarget(domain),
                // The row's own permissions: the list spans domains
                ...(isDomainDeleting(domain)
                  ? { isDisabled: true }
                  : domain.name === DEFAULT_DOMAIN
                    ? {
                        isAriaDisabled: true,
                        tooltipProps: {
                          content:
                            "El dominio predeterminado no se puede eliminar.",
                        },
                      }
                    : domain.permissions?.includes("xhandler.delete_domain")
                      ? {}
                      : domainDeniedProps("xhandler.delete_domain")),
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
    isLoading,
    error,
    isEmpty: rows.length === 0,
    emptyState: (
      <TableEmptyState
        title={
          pagination.page > 1
            ? "No hay más dominios"
            : "Aún no perteneces a ningún dominio"
        }
        body="Crea un dominio, si puedes, o pide a un administrador de un dominio que te asigne un rol en él."
        filteredTitle="Ningún dominio coincide con el filtro"
        isFiltered={!!filters.nombre.trim()}
        onClearFilters={clearAllFilters}
      />
    ),
  });

  const pager = (variant: PaginationVariant) => (
    <ListPagination
      variant={variant}
      itemCount={estimateItemCount({ pagination, pageSize: data.length })}
      isCountEstimated
      pagination={pagination}
      onPaginationChange={setPagination}
    />
  );

  return (
    <>
      <DocumentTitle title="Dominios" />
      <PageSection>
        <Flex
          justifyContent={{ default: "justifyContentSpaceBetween" }}
          alignItems={{ default: "alignItemsCenter" }}
        >
          <FlexItem>
            <Content component={ContentVariants.h1}>Dominios</Content>
            <Content component={ContentVariants.p}>
              Los dominios en los que tienes un rol y cuántos permisos te da
              cada uno.
            </Content>
          </FlexItem>
          <FlexItem>
            <GatedButton
              variant="primary"
              onClick={() => setIsCreateOpen(true)}
              {...disabledProps("xhandler.add_domain")}
            >
              Nuevo dominio
            </GatedButton>
          </FlexItem>
        </Flex>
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
            pagination={pager(PaginationVariant.top)}
          />
          <DataViewTable
            aria-label="Tabla de dominios"
            columns={columns}
            rows={rows}
            bodyStates={bodyStates}
          />
          <DataViewToolbar pagination={pager(PaginationVariant.bottom)} />
        </DataView>
      </PageSection>
      <ConfirmActionModal
        isOpen={deleteTarget !== null}
        title="¿Eliminar el dominio?"
        titleIconVariant="warning"
        body="Solo se puede eliminar un dominio sin empresas. Se borran para siempre sus datos, accesos y archivos, y su nombre queda libre; si necesitas conservar sus comprobantes, descarga antes una exportación. No se puede deshacer."
        confirmText={deleteTarget?.name ?? ""}
        confirmLabel="Eliminar"
        confirmVariant="danger"
        isConfirming={deleteDomain.isPending}
        onConfirm={() =>
          deleteTarget &&
          deleteDomain.mutate(deleteTarget, {
            onSuccess: () => setDeleteTarget(null),
          })
        }
        onCancel={() => setDeleteTarget(null)}
      />
      <CreateDomainModal
        isOpen={isCreateOpen}
        onClose={() => setIsCreateOpen(false)}
      />
    </>
  );
};
