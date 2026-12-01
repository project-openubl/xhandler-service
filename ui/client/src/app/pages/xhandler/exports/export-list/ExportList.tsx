import type React from "react";
import { useState } from "react";

import dayjs from "dayjs";

import {
  Button,
  Content,
  ContentVariants,
  Form,
  FormGroup,
  Label,
  Modal,
  ModalBody,
  ModalFooter,
  ModalHeader,
  PageSection,
  PaginationVariant,
  TextInput,
  ToolbarItem,
} from "@patternfly/react-core";
import {
  DataView,
  DataViewTable,
  DataViewToolbar,
} from "@patternfly/react-data-view";
import { ActionsColumn, type IAction } from "@patternfly/react-table";

import type { DomainExport, DomainExporter } from "@app/client/xhandler";
import { ConfirmActionModal } from "@app/components/ConfirmActionModal";
import { dataViewBodyStates } from "@app/components/dataViewStates";
import { DocumentTitle } from "@app/components/DocumentTitle";
import { DomainContextSelector } from "@app/components/DomainContextSelector";
import { GatedButton } from "@app/components/GatedButton";
import { ListPagination } from "@app/components/ListPagination";
import { TableEmptyState } from "@app/components/TableEmptyState";
import { UnauthorizedState } from "@app/components/UnauthorizedState";
import {
  DEFAULT_REFETCH_INTERVAL,
  RENDER_DATETIME_FORMAT,
} from "@app/constants";
import { useNotifications } from "@app/hooks/useNotifications";
import { usePersistentState } from "@app/hooks/usePersistentState";
import { usePlatformRoles } from "@app/hooks/usePlatformRoles";
import { useTaskReporter } from "@app/hooks/useTaskReporter";
import {
  exportParts,
  exportStatus,
  idOfHref,
  useExportCreateMutation,
  useExporterCreateMutation,
  useExporterDeleteMutation,
  useExportersListQuery,
  useExportFileDownloadMutation,
  useExportsListQuery,
} from "@app/queries/xhandler/exports";
import { getMutationErrorMessage } from "@app/utils/apiError";
import type { DataViewTh } from "@app/utils/dataViewTypes";
import { PAGINATION_LIST_STATE, toPageParams } from "@app/utils/listState";

import { EXPORT_STATUS_PRESENTATION, formatBytes } from "./exportPresentation";

const formatTime = (value: string | undefined): string =>
  value ? dayjs(value).format(RENDER_DATETIME_FORMAT) : "-";

interface IExporterExportsProps {
  exporter: DomainExporter;
}

/** One exporter's exports, with their files to download (polled while one is being built). */
const ExporterExports: React.FC<IExporterExportsProps> = ({ exporter }) => {
  const { addNotification } = useNotifications();
  // Not the screen's main list: kept in component state (ADR 0008)
  const [pagination, setPagination] = usePersistentState({
    ...PAGINATION_LIST_STATE.pagination,
    storage: "state",
  });
  const { data, isLoading, error } = useExportsListQuery({
    exporterId: idOfHref(exporter.xh_href),
    params: toPageParams(pagination),
    options: {
      // Server-derived state: poll while an export's task is still writing it
      refetchInterval: (query) =>
        query.state.data?.results?.some((e) => exportStatus(e) === "pending")
          ? DEFAULT_REFETCH_INTERVAL
          : false,
    },
  });
  const download = useExportFileDownloadMutation({
    onError: (err) =>
      addNotification({
        variant: "danger",
        ...getMutationErrorMessage({
          error: err,
          fallback: "No se pudo descargar el archivo",
        }),
      }),
  });

  const actionsFor = (item: DomainExport): IAction[] =>
    exportStatus(item) === "done"
      ? exportParts(item).map((part) => ({
          title: `Descargar ${part.name}${part.size !== undefined ? ` (${formatBytes(part.size)})` : ""}`,
          onClick: () => download.mutate({ export: item, part }),
        }))
      : [
          {
            title: "Descargar",
            isAriaDisabled: true,
            tooltipProps: {
              content:
                "Los archivos se descargan cuando la exportación está lista.",
            },
          },
        ];

  const columns: DataViewTh[] = [
    { cell: "Solicitada", props: { width: 30 } },
    { cell: "Estado", props: { width: 20 } },
    { cell: "Comprobantes", props: { width: 25 } },
    { cell: "Archivos", props: { width: 25 } },
    { cell: "" },
  ];
  const rows = (data?.results ?? []).map((item) => {
    const status = exportStatus(item);
    const { label, color } = EXPORT_STATUS_PRESENTATION[status];
    const index = item.output_file_info?.["indice.zip"];
    return {
      id: item.xh_href ?? "",
      row: [
        { cell: formatTime(item.xh_created) },
        {
          cell: (
            <Label color={color} isCompact>
              {label}
            </Label>
          ),
        },
        {
          cell:
            index?.documents !== undefined && index.documents !== null
              ? index.documents.toLocaleString("es-PE")
              : "-",
        },
        { cell: status === "done" ? String(exportParts(item).length) : "-" },
        {
          cell: (
            <ActionsColumn
              items={actionsFor(item)}
              popperProps={{ position: "right" }}
            />
          ),
          props: { isActionCell: true },
        },
      ],
    };
  });

  const { activeState, bodyStates } = dataViewBodyStates({
    columnCount: columns.length,
    isLoading,
    error,
    isEmpty: rows.length === 0,
    emptyState: (
      <TableEmptyState
        title="No hay exportaciones"
        body="Una exportación reúne los archivos de todos los comprobantes del dominio."
      />
    ),
  });

  return (
    <DataView activeState={activeState}>
      <DataViewToolbar
        pagination={
          <ListPagination
            variant={PaginationVariant.top}
            itemCount={data?.count ?? 0}
            pagination={pagination}
            onPaginationChange={setPagination}
          />
        }
      />
      <DataViewTable
        aria-label={`Exportaciones de ${exporter.name}`}
        columns={columns}
        rows={rows}
        bodyStates={bodyStates}
      />
    </DataView>
  );
};

interface INewExporterModalProps {
  isOpen: boolean;
  onClose: () => void;
}

/** Names a new exporter (pulpcore's exporters are named, unique in the domain). */
const NewExporterModal: React.FC<INewExporterModalProps> = ({
  isOpen,
  onClose,
}) => {
  const { addNotification } = useNotifications();
  const [name, setName] = useState("");
  const create = useExporterCreateMutation({
    onSuccess: (exporter) =>
      addNotification({
        variant: "success",
        title: `Se creó el exportador ${exporter.name}`,
      }),
    onError: (err) =>
      addNotification({
        variant: "danger",
        ...getMutationErrorMessage({
          error: err,
          fallback: "No se pudo crear el exportador",
        }),
      }),
  });
  const close = () => {
    setName("");
    onClose();
  };
  return (
    <Modal isOpen={isOpen} onClose={close} variant="small">
      <ModalHeader title="Nuevo exportador" />
      <ModalBody>
        <Form
          id="new-exporter"
          onSubmit={(event) => {
            event.preventDefault();
            if (name.trim()) {
              create.mutate(name.trim(), { onSuccess: close });
            }
          }}
        >
          <FormGroup label="Nombre" fieldId="new-exporter-name" isRequired>
            <TextInput
              id="new-exporter-name"
              value={name}
              onChange={(_event, value) => setName(value)}
            />
          </FormGroup>
        </Form>
      </ModalBody>
      <ModalFooter>
        <Button
          type="submit"
          form="new-exporter"
          isDisabled={!name.trim() || create.isPending}
          isLoading={create.isPending}
        >
          Crear
        </Button>
        <Button variant="link" onClick={close}>
          Cancelar
        </Button>
      </ModalFooter>
    </Modal>
  );
};

/**
 * The domain's exporters and their exports, as pulpcore's exporters (superuser only): every
 * document's XML, CDR, PDF and JSON plus the receptions, in ZIP files (DESIGN.md §13).
 */
export const ExportList: React.FC = () => {
  const { addNotification } = useNotifications();
  const { reportStarted } = useTaskReporter();
  const isSuperuser = usePlatformRoles().has("platform-admin");
  const [pagination, setPagination] = usePersistentState({
    ...PAGINATION_LIST_STATE.pagination,
    storage: "url",
  });
  const [selected, setSelected] = useState<DomainExporter | null>(null);
  const [isNewOpen, setIsNewOpen] = useState(false);
  const [deleteTarget, setDeleteTarget] = useState<DomainExporter | null>(null);

  const { data, isLoading, error } = useExportersListQuery({
    params: { ...toPageParams(pagination), ordering: "name" },
    options: { enabled: isSuperuser },
  });

  const errorToast = (fallback: string) => (err: unknown) =>
    addNotification({
      variant: "danger",
      ...getMutationErrorMessage({ error: err, fallback }),
    });
  const createExport = useExportCreateMutation({
    onSuccess: (response, exporter) =>
      reportStarted({
        response,
        title: `Se solicitó una exportación con ${exporter.name}`,
        description:
          "Una tarea la genera; podrás descargar sus archivos cuando esté lista.",
      }),
    onError: errorToast("No se pudo solicitar la exportación"),
  });
  const deleteExporter = useExporterDeleteMutation({
    onSuccess: (response, exporter) =>
      reportStarted({
        response,
        title: `Se está eliminando el exportador ${exporter.name}`,
      }),
    onError: errorToast("No se pudo eliminar el exportador"),
  });

  const columns: DataViewTh[] = [
    { cell: "Exportador", props: { width: 50 } },
    { cell: "Última exportación", props: { width: 50 } },
    { cell: "" },
  ];
  const rows = (data?.results ?? []).map((exporter) => ({
    id: exporter.xh_href ?? "",
    row: [
      {
        cell: (
          <Button variant="link" isInline onClick={() => setSelected(exporter)}>
            {exporter.name}
          </Button>
        ),
        props: { modifier: "truncate" as const },
      },
      { cell: exporter.last_export ? "Lista para descargar" : "-" },
      {
        cell: (
          <ActionsColumn
            items={[
              {
                title: "Exportar",
                onClick: () => createExport.mutate(exporter),
              },
              {
                title: "Ver exportaciones",
                onClick: () => setSelected(exporter),
              },
              { title: "Eliminar", onClick: () => setDeleteTarget(exporter) },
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
    emptyState: <TableEmptyState title="No hay exportadores" />,
  });

  const pager = (variant: PaginationVariant) => (
    <ListPagination
      variant={variant}
      itemCount={data?.count ?? 0}
      pagination={pagination}
      onPaginationChange={setPagination}
    />
  );

  return (
    <>
      <DocumentTitle title="Exportaciones" />
      <DomainContextSelector />
      <PageSection>
        <Content component={ContentVariants.h1}>Exportaciones</Content>
        <Content component={ContentVariants.p}>
          Exportadores del dominio, como los de Pulp: cada exportación reúne
          todos los comprobantes (XML, CDR, PDF y JSON) y las recepciones, en
          archivos ZIP.
        </Content>
      </PageSection>
      <PageSection>
        {isSuperuser ? (
          <DataView activeState={activeState}>
            <DataViewToolbar
              actions={
                <ToolbarItem>
                  <GatedButton
                    variant="primary"
                    onClick={() => setIsNewOpen(true)}
                  >
                    Nuevo exportador
                  </GatedButton>
                </ToolbarItem>
              }
              pagination={pager(PaginationVariant.top)}
            />
            <DataViewTable
              aria-label="Tabla de exportadores"
              columns={columns}
              rows={rows}
              bodyStates={bodyStates}
            />
            <DataViewToolbar pagination={pager(PaginationVariant.bottom)} />
          </DataView>
        ) : (
          <UnauthorizedState description="Solo los administradores de la plataforma exportan los datos de un dominio, como los exportadores de Pulp." />
        )}
      </PageSection>
      {isSuperuser && selected ? (
        <PageSection>
          <Content component={ContentVariants.h2}>
            Exportaciones de {selected.name}
          </Content>
          <ExporterExports key={selected.xh_href} exporter={selected} />
        </PageSection>
      ) : null}
      <NewExporterModal
        isOpen={isNewOpen}
        onClose={() => setIsNewOpen(false)}
      />
      <ConfirmActionModal
        isOpen={deleteTarget !== null}
        title="¿Eliminar el exportador?"
        body={`Se eliminan ${deleteTarget?.name ?? "el exportador"} y sus exportaciones (sus archivos quedan huérfanos hasta la limpieza). No se puede deshacer.`}
        confirmLabel="Eliminar"
        isConfirming={deleteExporter.isPending}
        onConfirm={() =>
          deleteTarget &&
          deleteExporter.mutate(deleteTarget, {
            onSuccess: () => {
              if (selected?.xh_href === deleteTarget.xh_href) {
                setSelected(null);
              }
              setDeleteTarget(null);
            },
          })
        }
        onCancel={() => setDeleteTarget(null)}
      />
    </>
  );
};
