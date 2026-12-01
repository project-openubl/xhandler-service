import type React from "react";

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

import { ClearFiltersButton } from "@app/components/ClearFiltersButton";
import { dataViewBodyStates } from "@app/components/dataViewStates";
import { DocumentTitle } from "@app/components/DocumentTitle";
import { ListPagination } from "@app/components/ListPagination";
import { PlatformAdminGate } from "@app/components/PlatformAdminGate";
import { TableEmptyState } from "@app/components/TableEmptyState";
import { RENDER_DATE_FORMAT } from "@app/constants";
import { useDebouncedValue } from "@app/hooks/useDebouncedValue";
import { usePersistentState } from "@app/hooks/usePersistentState";
import { useAdminDomainListQuery } from "@app/queries/xhandler/platformDomains";
import type { DataViewTh } from "@app/utils/dataViewTypes";
import { toPageParams } from "@app/utils/listState";

import { PLATFORM_DOMAIN_LIST_STATE } from "./platformDomainListState";

/** Every domain of the platform, searchable by name (ADR 0012). Platform admins only. */
export const PlatformDomainList: React.FC = () => (
  <PlatformAdminGate>
    <PlatformDomainListContent />
  </PlatformAdminGate>
);

const PlatformDomainListContent: React.FC = () => {
  const [pagination, setPagination] = usePersistentState({
    ...PLATFORM_DOMAIN_LIST_STATE.pagination,
    storage: "url",
  });
  const [filters, setFilters] = usePersistentState({
    ...PLATFORM_DOMAIN_LIST_STATE.filters,
    storage: "url",
  });
  const toFirstPage = () => setPagination((prev) => ({ ...prev, page: 1 }));
  const clearAllFilters = () => {
    setFilters(PLATFORM_DOMAIN_LIST_STATE.filters.defaultValue);
    toFirstPage();
  };
  const debouncedNombre = useDebouncedValue({ value: filters.nombre.trim() });

  const { data, isLoading, error } = useAdminDomainListQuery({
    params: {
      ...toPageParams(pagination),
      name__icontains: debouncedNombre || undefined,
      ordering: "-xh_created",
    },
  });
  const domains = data?.results ?? [];

  const columns: DataViewTh[] = [
    { cell: "Dominio", props: { width: 35 } },
    { cell: "Descripción", props: { width: 45 } },
    { cell: "Creado", props: { width: 20 } },
  ];

  const rows = domains.map((domain) => ({
    id: domain.prn ?? domain.name ?? "",
    row: [
      {
        cell: domain.name ? (
          <Link
            to="/plataforma/dominios/$domain"
            params={{ domain: domain.name }}
          >
            {domain.name}
          </Link>
        ) : (
          "-"
        ),
        props: { modifier: "truncate" as const },
      },
      {
        cell: domain.description || "-",
        props: { modifier: "truncate" as const },
      },
      {
        cell: domain.xh_created
          ? dayjs(domain.xh_created).format(RENDER_DATE_FORMAT)
          : "-",
      },
    ],
  }));

  const pager = (variant: PaginationVariant) => (
    <ListPagination
      variant={variant}
      itemCount={data?.count ?? 0}
      pagination={pagination}
      onPaginationChange={setPagination}
    />
  );

  const isFiltered = !!filters.nombre.trim();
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
            : "La plataforma aún no tiene dominios"
        }
        isFiltered={isFiltered}
        onClearFilters={clearAllFilters}
      />
    ),
  });

  return (
    <>
      <DocumentTitle title="Dominios de la plataforma" />
      <PageSection>
        <Content component={ContentVariants.h1}>
          Dominios de la plataforma
        </Content>
        <Content component={ContentVariants.p}>
          Todos los dominios, con su estado. Desde aquí no se ven sus
          comprobantes.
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
            pagination={pager(PaginationVariant.top)}
          />
          <DataViewTable
            aria-label="Tabla de dominios de la plataforma"
            columns={columns}
            rows={rows}
            bodyStates={bodyStates}
          />
          <DataViewToolbar pagination={pager(PaginationVariant.bottom)} />
        </DataView>
      </PageSection>
    </>
  );
};
