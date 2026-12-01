import type React from "react";
import { useId, useState } from "react";

import {
  Button,
  Content,
  ContentVariants,
  Form,
  FormGroup,
  FormHelperText,
  HelperText,
  HelperTextItem,
  Label,
  Modal,
  ModalBody,
  ModalFooter,
  ModalHeader,
  PageSection,
  PaginationVariant,
  TextArea,
} from "@patternfly/react-core";
import {
  DataView,
  DataViewFilters,
  DataViewTable,
  DataViewTextFilter,
  DataViewToolbar,
} from "@patternfly/react-data-view";
import { ActionsColumn } from "@patternfly/react-table";

import type { AccessPolicy } from "@app/client/xhandler";
import { ClearFiltersButton } from "@app/components/ClearFiltersButton";
import { ConfirmActionModal } from "@app/components/ConfirmActionModal";
import { dataViewBodyStates } from "@app/components/dataViewStates";
import { DocumentTitle } from "@app/components/DocumentTitle";
import { FormSubmitError } from "@app/components/FormSubmitError";
import { IamGate } from "@app/components/IamGate";
import { ListPagination } from "@app/components/ListPagination";
import { TableEmptyState } from "@app/components/TableEmptyState";
import { useDebouncedValue } from "@app/hooks/useDebouncedValue";
import { useNotifications } from "@app/hooks/useNotifications";
import { usePersistentState } from "@app/hooks/usePersistentState";
import { useSubmitError } from "@app/hooks/useSubmitError";
import {
  useAccessPoliciesListQuery,
  useAccessPolicyResetMutation,
  useAccessPolicyUpdateMutation,
} from "@app/queries/xhandler/accessPolicies";
import { getMutationErrorMessage } from "@app/utils/apiError";
import type { DataViewTh } from "@app/utils/dataViewTypes";
import { toPageParams } from "@app/utils/listState";
import { columnSort } from "@app/utils/sortHelpers";

import {
  ACCESS_POLICY_LIST_STATE,
  ACCESS_POLICY_SORT_KEYS,
} from "./accessPolicyListState";

/** Who may call each endpoint (viewset), as pulp-ui-2's Access policies page. */
export const AccessPolicyList: React.FC = () => (
  <IamGate
    permission="xhandler.view_accesspolicy"
    description="Solo un administrador de la plataforma ve las políticas de acceso."
  >
    <AccessPolicyListContent />
  </IamGate>
);

const AccessPolicyListContent: React.FC = () => {
  const { addNotification } = useNotifications();
  const [editTarget, setEditTarget] = useState<AccessPolicy | null>(null);
  const [resetTarget, setResetTarget] = useState<AccessPolicy | null>(null);
  const [pagination, setPagination] = usePersistentState({
    ...ACCESS_POLICY_LIST_STATE.pagination,
    storage: "url",
  });
  const [sort, setSort] = usePersistentState({
    ...ACCESS_POLICY_LIST_STATE.sort,
    storage: "url",
  });
  const [filters, setFilters] = usePersistentState({
    ...ACCESS_POLICY_LIST_STATE.filters,
    storage: "url",
  });
  const toFirstPage = () => setPagination((prev) => ({ ...prev, page: 1 }));
  const { sortProps } = columnSort({
    columnKeys: ACCESS_POLICY_SORT_KEYS,
    sort,
    onSort: (next) => {
      setSort(next);
      toFirstPage();
    },
  });
  const clearAllFilters = () => {
    setFilters(ACCESS_POLICY_LIST_STATE.filters.defaultValue);
    toFirstPage();
  };
  const debouncedViewset = useDebouncedValue({ value: filters.viewset.trim() });
  const { data, isLoading, error } = useAccessPoliciesListQuery({
    params: {
      ...toPageParams(pagination),
      ordering: `${sort.direction === "desc" ? "-" : ""}${sort.sortBy}`,
      viewset_name__icontains: debouncedViewset || undefined,
    },
  });
  const reset = useAccessPolicyResetMutation({
    onSuccess: (policy) =>
      addNotification({
        variant: "success",
        title: `La política ${policy.viewset_name} volvió a su valor por defecto`,
      }),
    onError: (err) =>
      addNotification({
        variant: "danger",
        ...getMutationErrorMessage({
          error: err,
          fallback: "No se pudo restablecer la política",
        }),
      }),
  });

  const policies = data?.results ?? [];
  const columns: DataViewTh[] = [
    { cell: "Viewset", props: { sort: sortProps("viewset_name"), width: 60 } },
    { cell: "Sentencias", props: { width: 20 } },
    { cell: "Estado", props: { sort: sortProps("customized"), width: 20 } },
    { cell: "" },
  ];
  const rows = policies.map((policy) => ({
    id: policy.xh_href,
    row: [
      { cell: policy.viewset_name },
      { cell: String(policy.statements.length) },
      {
        cell: policy.customized ? (
          <Label color="orange" isCompact>
            Personalizada
          </Label>
        ) : (
          <Label isCompact>Por defecto</Label>
        ),
      },
      {
        cell: (
          <ActionsColumn
            items={[
              { title: "Editar", onClick: () => setEditTarget(policy) },
              {
                title: "Restablecer",
                onClick: () => setResetTarget(policy),
                ...(policy.customized
                  ? {}
                  : {
                      isAriaDisabled: true,
                      tooltipProps: { content: "Ya es la de por defecto." },
                    }),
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
        title="No hay políticas de acceso"
        isFiltered={!!debouncedViewset}
        onClearFilters={clearAllFilters}
      />
    ),
  });

  return (
    <>
      <DocumentTitle title="Políticas de acceso" />
      <PageSection>
        <Content component={ContentVariants.h1}>Políticas de acceso</Content>
        <Content component={ContentVariants.p}>
          Cada política decide quién puede llamar a un endpoint. Cambiarlas es
          avanzado: restablece una política para volver a su valor por defecto.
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
                onChange={(_key, next) => {
                  setFilters((prev) => ({ ...prev, ...next }));
                  toFirstPage();
                }}
                values={filters}
              >
                <DataViewTextFilter
                  filterId="viewset"
                  title="Viewset"
                  placeholder="Filtrar por viewset"
                />
              </DataViewFilters>
            }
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
            aria-label="Tabla de políticas de acceso"
            columns={columns}
            rows={rows}
            bodyStates={bodyStates}
          />
        </DataView>
      </PageSection>
      <Modal
        isOpen={editTarget !== null}
        onClose={() => setEditTarget(null)}
        variant="medium"
        aria-labelledby="access-policy-modal-title"
      >
        {editTarget ? (
          <AccessPolicyForm
            policy={editTarget}
            onClose={() => setEditTarget(null)}
          />
        ) : null}
      </Modal>
      <ConfirmActionModal
        isOpen={resetTarget !== null}
        title="¿Restablecer la política?"
        body={`Se pierden los cambios hechos a ${resetTarget?.viewset_name ?? ""}.`}
        confirmLabel="Restablecer"
        confirmVariant="primary"
        isConfirming={reset.isPending}
        onConfirm={() =>
          resetTarget &&
          reset.mutate(resetTarget, { onSuccess: () => setResetTarget(null) })
        }
        onCancel={() => setResetTarget(null)}
      />
    </>
  );
};

interface IAccessPolicyFormProps {
  policy: AccessPolicy;
  onClose: () => void;
}

const asJson = (value: unknown) => JSON.stringify(value ?? null, null, 2);

/** The policy's three JSON parts, edited as text, as pulp-ui-2's edit modal. */
const AccessPolicyForm: React.FC<IAccessPolicyFormProps> = ({
  policy,
  onClose,
}) => {
  const formId = useId();
  const { addNotification } = useNotifications();
  const { submitError, setSubmitError, clearSubmitError } = useSubmitError();
  const [statements, setStatements] = useState(() => asJson(policy.statements));
  const [hooks, setHooks] = useState(() => asJson(policy.creation_hooks));
  const [scoping, setScoping] = useState(() => asJson(policy.queryset_scoping));
  const [parseError, setParseError] = useState<string | null>(null);
  const update = useAccessPolicyUpdateMutation({
    onSuccess: (saved) =>
      addNotification({
        variant: "success",
        title: `Se guardó la política ${saved.viewset_name}`,
      }),
    onError: (error) =>
      setSubmitError(
        getMutationErrorMessage({
          error,
          fallback: "No se pudo guardar la política",
        }),
      ),
  });

  const onSubmit = () => {
    clearSubmitError();
    try {
      const body = {
        statements: JSON.parse(statements) as AccessPolicy["statements"],
        creation_hooks: JSON.parse(hooks) as AccessPolicy["creation_hooks"],
        queryset_scoping: (JSON.parse(scoping) ??
          {}) as AccessPolicy["queryset_scoping"],
      };
      setParseError(null);
      update.mutate({ policy, body }, { onSuccess: onClose });
    } catch {
      setParseError("Alguno de los campos no es JSON válido.");
    }
  };

  const field = (
    id: string,
    label: string,
    value: string,
    onChange: (next: string) => void,
    help: string,
  ) => (
    <FormGroup label={label} fieldId={`${formId}-${id}`}>
      <TextArea
        id={`${formId}-${id}`}
        value={value}
        onChange={(_event, next) => onChange(next)}
        resizeOrientation="vertical"
        rows={8}
        aria-label={label}
      />
      <FormHelperText>
        <HelperText>
          <HelperTextItem>{help}</HelperTextItem>
        </HelperText>
      </FormHelperText>
    </FormGroup>
  );

  return (
    <>
      <ModalHeader
        title={`Editar la política ${policy.viewset_name}`}
        labelId="access-policy-modal-title"
      />
      <ModalBody>
        <Form
          id={formId}
          onSubmit={(event) => {
            event.preventDefault();
            onSubmit();
          }}
        >
          <FormSubmitError error={submitError} />
          {parseError ? (
            <HelperText>
              <HelperTextItem variant="error">{parseError}</HelperTextItem>
            </HelperText>
          ) : null}
          {field(
            "statements",
            "Sentencias",
            statements,
            setStatements,
            "Las sentencias allow/deny que se evalúan en cada pedido.",
          )}
          {field(
            "hooks",
            "Funciones al crear",
            hooks,
            setHooks,
            "Los roles que se asignan al crear un objeto de este viewset.",
          )}
          {field(
            "scoping",
            "Alcance de las listas",
            scoping,
            setScoping,
            "Cómo se limitan las listas a lo que el usuario puede ver; null lo apaga.",
          )}
        </Form>
      </ModalBody>
      <ModalFooter>
        <Button
          variant="primary"
          type="submit"
          form={formId}
          isLoading={update.isPending}
          isDisabled={update.isPending}
        >
          Guardar
        </Button>
        <Button variant="link" onClick={onClose}>
          Cancelar
        </Button>
      </ModalFooter>
    </>
  );
};
