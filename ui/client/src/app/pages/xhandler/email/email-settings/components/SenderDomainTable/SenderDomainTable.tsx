import type React from "react";
import { useState } from "react";

import dayjs from "dayjs";

import {
  ClipboardCopy,
  Label,
  PaginationVariant,
  ToolbarItem,
} from "@patternfly/react-core";
import {
  DataView,
  DataViewTable,
  DataViewToolbar,
} from "@patternfly/react-data-view";
import { ActionsColumn, type IAction } from "@patternfly/react-table";

import type { SenderDomainView } from "@app/client/xhandler";
import { dataViewBodyStates } from "@app/components/dataViewStates";
import { GatedButton } from "@app/components/GatedButton";
import { ListPagination } from "@app/components/ListPagination";
import { TableEmptyState } from "@app/components/TableEmptyState";
import { RENDER_DATETIME_FORMAT } from "@app/constants";
import { useDomainPermissions } from "@app/hooks/useDomainPermissions";
import { useNotifications } from "@app/hooks/useNotifications";
import { usePersistentState } from "@app/hooks/usePersistentState";
import {
  useSenderDomainsListQuery,
  useSenderDomainVerifyMutation,
} from "@app/queries/xhandler/email";
import { getMutationErrorMessage } from "@app/utils/apiError";
import type { DataViewTh } from "@app/utils/dataViewTypes";
import { PAGINATION_STATE, toPageParams } from "@app/utils/listState";

import { AddSenderDomainModal } from "../AddSenderDomainModal";

/** Inline copy; `inline-compact` ignores `textAriaLabel`, so the button carries the name. */
const copyable = (text: string | undefined, copyAriaLabel: string) =>
  text ? (
    <ClipboardCopy
      isReadOnly
      variant="inline-compact"
      hoverTip="Copiar"
      clickTip="Copiado"
      copyAriaLabel={copyAriaLabel}
    >
      {text}
    </ClipboardCopy>
  ) : (
    "-"
  );

/** The domain's sender domains and the TXT records that verify them (DESIGN.md §11.6). */
export const SenderDomainTable: React.FC = () => {
  const { addNotification } = useNotifications();
  const { can, disabledProps } = useDomainPermissions();
  const [isAddOpen, setIsAddOpen] = useState(false);
  const [pagination, setPagination] = usePersistentState({
    ...PAGINATION_STATE,
    storage: "url",
  });

  // GET /sender-domains is unpaged (a handful per domain): read whole, paged on screen.
  const { data, isLoading, error } = useSenderDomainsListQuery({});
  const senderDomains = data ?? [];
  const { limit, offset } = toPageParams(pagination);
  const pageDomains = senderDomains.slice(offset, offset + limit);

  const verify = useSenderDomainVerifyMutation({
    // A missing TXT record answers 409 with the record it looked for.
    onSuccess: (senderDomain) =>
      addNotification({
        variant: "success",
        title: `El dominio de correo ${senderDomain.domain ?? ""} está verificado`,
      }),
    onError: (err) =>
      addNotification({
        variant: "danger",
        ...getMutationErrorMessage({
          error: err,
          fallback: "No se pudo verificar el dominio de correo",
        }),
      }),
  });

  const actionsFor = (senderDomain: SenderDomainView): IAction[] => [
    {
      title: "Verificar",
      onClick: () => verify.mutate(senderDomain),
      isAriaDisabled: !can("xhandler.change_sender_domain"),
      tooltipProps: disabledProps("xhandler.change_sender_domain").tooltipProps,
    },
  ];

  const columns: DataViewTh[] = [
    { cell: "Dominio de correo", props: { width: 20 } },
    { cell: "Registro TXT (nombre)", props: { width: 30 } },
    { cell: "Registro TXT (valor)", props: { width: 30 } },
    { cell: "Estado", props: { width: 20 } },
    { cell: "" },
  ];

  const rows = pageDomains.map((senderDomain) => ({
    id: senderDomain.id ?? senderDomain.domain ?? "",
    row: [
      { cell: senderDomain.domain ?? "-" },
      {
        cell: copyable(
          senderDomain.txt_name,
          "Copiar el nombre del registro TXT",
        ),
      },
      {
        cell: copyable(
          senderDomain.txt_value,
          "Copiar el valor del registro TXT",
        ),
      },
      {
        cell: senderDomain.verified_at ? (
          <Label color="green" isCompact>
            Verificado el{" "}
            {dayjs(senderDomain.verified_at).format(RENDER_DATETIME_FORMAT)}
          </Label>
        ) : (
          <Label color="orange" isCompact>
            Sin verificar
          </Label>
        ),
      },
      {
        cell: (
          <ActionsColumn
            items={actionsFor(senderDomain)}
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
        title="No hay dominios de correo"
        body="Sin un dominio de correo verificado, los correos salen con la dirección de la plataforma."
      />
    ),
  });

  const pager = (variant: PaginationVariant) => (
    <ListPagination
      variant={variant}
      itemCount={senderDomains.length}
      pagination={pagination}
      onPaginationChange={setPagination}
    />
  );

  return (
    <>
      <DataView activeState={activeState}>
        <DataViewToolbar
          actions={
            <ToolbarItem>
              <GatedButton
                variant="primary"
                onClick={() => setIsAddOpen(true)}
                {...disabledProps("xhandler.change_sender_domain")}
              >
                Nuevo dominio de correo
              </GatedButton>
            </ToolbarItem>
          }
          pagination={pager(PaginationVariant.top)}
        />
        <DataViewTable
          aria-label="Tabla de dominios de correo"
          columns={columns}
          rows={rows}
          bodyStates={bodyStates}
        />
        <DataViewToolbar pagination={pager(PaginationVariant.bottom)} />
      </DataView>
      {isAddOpen ? (
        <AddSenderDomainModal onClose={() => setIsAddOpen(false)} />
      ) : null}
    </>
  );
};
