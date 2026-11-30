import type React from "react";
import { useId, useState } from "react";
import { useForm } from "react-hook-form";

import { yupResolver } from "@hookform/resolvers/yup";
import { Link, useNavigate } from "@tanstack/react-router";

import {
  ActionGroup,
  Breadcrumb,
  BreadcrumbItem,
  Button,
  Card,
  CardBody,
  Content,
  ContentVariants,
  Form,
  PageSection,
} from "@patternfly/react-core";

import { ControlledTextField } from "@app/components/ControlledTextField";
import { DocumentTitle } from "@app/components/DocumentTitle";
import { FormSubmitError } from "@app/components/FormSubmitError";
import { UnauthorizedState } from "@app/components/UnauthorizedState";
import { useDomainPermissions } from "@app/hooks/useDomainPermissions";
import { useNotifications } from "@app/hooks/useNotifications";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";
import { useSubmitError } from "@app/hooks/useSubmitError";
import { useCompanyCreateMutation } from "@app/queries/xhandler/companies";
import { getMutationErrorMessage } from "@app/utils/apiError";

import { companyCreateSchema } from "./companyCreateSchema";

/** Registers a company (RUC) in the domain; it starts unverified, in SUNAT beta. */
export const CompanyCreate: React.FC = () => {
  const formId = useId();
  const domain = useSelectedDomain();
  const navigate = useNavigate();
  const { addNotification } = useNotifications();
  const { can } = useDomainPermissions();
  const { submitError, setSubmitError, clearSubmitError } = useSubmitError();
  // One key per registration intent: a retry of the same submission reuses it.
  const [idempotencyKey] = useState(() => crypto.randomUUID());

  const { control, handleSubmit, formState } = useForm({
    resolver: yupResolver(companyCreateSchema),
    defaultValues: { ruc: "", razon_social: "", nombre_comercial: "" },
    mode: "onTouched",
  });

  const createCompany = useCompanyCreateMutation({
    onSuccess: (company) =>
      addNotification({
        variant: "success",
        title: `Se registró la empresa ${company.ruc ?? ""}`.trim(),
      }),
    onError: (error) =>
      setSubmitError(
        getMutationErrorMessage({
          error,
          fallback: "No se pudo registrar la empresa",
        }),
      ),
  });

  const onSubmit = handleSubmit((values) => {
    clearSubmitError();
    createCompany.mutate(
      {
        body: {
          ruc: values.ruc,
          razon_social: values.razon_social,
          nombre_comercial: values.nombre_comercial || undefined,
        },
        idempotencyKey,
      },
      {
        onSuccess: (company) =>
          company.id
            ? navigate({
                to: "/dominios/$domain/empresas/$companyId",
                params: { domain, companyId: company.id },
              })
            : navigate({
                to: "/dominios/$domain/empresas",
                params: { domain },
              }),
      },
    );
  });

  return (
    <>
      <DocumentTitle title="Nueva empresa" />
      <PageSection>
        <Breadcrumb>
          <BreadcrumbItem>
            <Link to="/dominios/$domain/empresas" params={{ domain }}>
              Empresas
            </Link>
          </BreadcrumbItem>
          <BreadcrumbItem isActive>Nueva empresa</BreadcrumbItem>
        </Breadcrumb>
        <Content component={ContentVariants.h1}>Nueva empresa</Content>
        <Content component={ContentVariants.p}>
          La empresa empieza en SUNAT beta y sin verificar; verifica su RUC con
          su usuario SOL antes de pasar a producción.
        </Content>
      </PageSection>
      <PageSection>
        {can("xhandler.add_company") ? (
          <Card>
            <CardBody>
              <Form id={formId} onSubmit={onSubmit} maxWidth="600px">
                <FormSubmitError error={submitError} />
                <ControlledTextField
                  control={control}
                  name="ruc"
                  label="RUC"
                  isRequired
                  inputMode="numeric"
                />
                <ControlledTextField
                  control={control}
                  name="razon_social"
                  label="Razón social"
                  isRequired
                />
                <ControlledTextField
                  control={control}
                  name="nombre_comercial"
                  label="Nombre comercial"
                />
                <ActionGroup>
                  <Button
                    type="submit"
                    form={formId}
                    isLoading={createCompany.isPending}
                    isDisabled={
                      createCompany.isPending || formState.isSubmitting
                    }
                  >
                    Registrar empresa
                  </Button>
                  <Button
                    variant="link"
                    onClick={() =>
                      navigate({
                        to: "/dominios/$domain/empresas",
                        params: { domain },
                      })
                    }
                  >
                    Cancelar
                  </Button>
                </ActionGroup>
              </Form>
            </CardBody>
          </Card>
        ) : (
          <UnauthorizedState description="No tienes permiso para registrar empresas en este dominio." />
        )}
      </PageSection>
    </>
  );
};
