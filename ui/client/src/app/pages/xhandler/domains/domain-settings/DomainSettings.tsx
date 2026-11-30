import type React from "react";
import { useId } from "react";
import { useForm } from "react-hook-form";

import { yupResolver } from "@hookform/resolvers/yup";
import { useNavigate } from "@tanstack/react-router";

import {
  ActionGroup,
  Alert,
  Card,
  CardBody,
  CardTitle,
  Content,
  ContentVariants,
  DescriptionList,
  DescriptionListDescription,
  DescriptionListGroup,
  DescriptionListTerm,
  Form,
  PageSection,
  Spinner,
  Stack,
  StackItem,
} from "@patternfly/react-core";

import { ControlledTextField } from "@app/components/ControlledTextField";
import { DocumentTitle } from "@app/components/DocumentTitle";
import { DomainContextSelector } from "@app/components/DomainContextSelector";
import { FormSubmitError } from "@app/components/FormSubmitError";
import { GatedButton } from "@app/components/GatedButton";
import { useDomainPermissions } from "@app/hooks/useDomainPermissions";
import { useNotifications } from "@app/hooks/useNotifications";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";
import { useSubmitError } from "@app/hooks/useSubmitError";
import {
  useDomainDetailQuery,
  useDomainUpdateMutation,
} from "@app/queries/xhandler/domains";
import {
  useNotificationSettingsMutation,
  useNotificationSettingsQuery,
} from "@app/queries/xhandler/notifications";
import { useLastDomainStore } from "@app/stores/useLastDomainStore";
import { getApiErrorKind, getMutationErrorMessage } from "@app/utils/apiError";
import { domainStatusLabel } from "@app/utils/domainPresentation";
import {
  DOMAIN_NAME_HELPER,
  domainSchema,
  type IDomainValues,
} from "@app/utils/domainSchema";

import { notificationEmailSchema } from "./notificationEmailSchema";

const permissionCount = (count: number) =>
  count === 1 ? "1 permiso" : `${count} permisos`;

/** The domain's data, its name and description, and its notification address. */
export const DomainSettings: React.FC = () => {
  const domainName = useSelectedDomain();
  const {
    data: domain,
    isLoading,
    error,
  } = useDomainDetailQuery({ domain: domainName });

  const domainBody = (() => {
    if (isLoading) return <Spinner aria-label="Cargando dominio" />;
    if (error || !domain) {
      const message = getMutationErrorMessage({
        error,
        fallback: "No se pudo cargar el dominio",
      });
      return (
        <Alert variant="danger" isInline title={message.title}>
          {message.description}
        </Alert>
      );
    }
    return (
      <DescriptionList
        aria-label="Datos del dominio"
        columnModifier={{ md: "2Col" }}
      >
        <DescriptionListGroup>
          <DescriptionListTerm>Nombre</DescriptionListTerm>
          <DescriptionListDescription>
            {domain.name ?? "-"}
          </DescriptionListDescription>
        </DescriptionListGroup>
        <DescriptionListGroup>
          <DescriptionListTerm>Descripción</DescriptionListTerm>
          <DescriptionListDescription>
            {domain.description || "-"}
          </DescriptionListDescription>
        </DescriptionListGroup>
        <DescriptionListGroup>
          <DescriptionListTerm>Estado</DescriptionListTerm>
          <DescriptionListDescription>
            {domainStatusLabel(domain.status)}
          </DescriptionListDescription>
        </DescriptionListGroup>
        <DescriptionListGroup>
          <DescriptionListTerm>
            Conservación de comprobantes
          </DescriptionListTerm>
          <DescriptionListDescription>
            {domain.retention_years !== undefined
              ? `${domain.retention_years} años`
              : "-"}
          </DescriptionListDescription>
        </DescriptionListGroup>
        <DescriptionListGroup>
          <DescriptionListTerm>Mis permisos</DescriptionListTerm>
          <DescriptionListDescription>
            {permissionCount(domain.permissions?.length ?? 0)}
          </DescriptionListDescription>
        </DescriptionListGroup>
      </DescriptionList>
    );
  })();

  return (
    <>
      <DocumentTitle title="Configuración del dominio" />
      <DomainContextSelector />
      <PageSection>
        <Content component={ContentVariants.h1}>
          Configuración del dominio
        </Content>
        <Content component={ContentVariants.p}>
          Los datos del dominio y a dónde llegan sus avisos.
        </Content>
      </PageSection>
      <PageSection>
        <Stack hasGutter>
          <StackItem>
            <Card>
              <CardTitle component="h2">Dominio</CardTitle>
              <CardBody>{domainBody}</CardBody>
            </Card>
          </StackItem>
          {domain ? (
            <StackItem>
              <DomainNameCard
                key={`${domain.name}/${domain.description ?? ""}`}
                name={domain.name ?? ""}
                description={domain.description ?? ""}
              />
            </StackItem>
          ) : null}
          <StackItem>
            <NotificationEmailCard />
          </StackItem>
        </Stack>
      </PageSection>
    </>
  );
};

interface IDomainNameCardProps {
  name: string;
  description: string;
}

/**
 * Renames the domain or changes its description (admin). A rename moves every page to the new
 * name, so it follows it (replacing the address) and old links stop working, as in Pulp.
 */
const DomainNameCard: React.FC<IDomainNameCardProps> = ({
  name,
  description,
}) => {
  const formId = useId();
  const navigate = useNavigate();
  const { addNotification } = useNotifications();
  const { disabledProps } = useDomainPermissions();
  const { submitError, setSubmitError, clearSubmitError } = useSubmitError();
  const { control, handleSubmit, setError } = useForm<IDomainValues>({
    resolver: yupResolver(domainSchema),
    defaultValues: { name, description },
    mode: "onTouched",
  });

  const update = useDomainUpdateMutation({
    onSuccess: (data) => {
      addNotification({
        variant: "success",
        title:
          data.name && data.name !== name
            ? `El dominio ahora se llama ${data.name}`
            : "Se guardaron los datos del dominio",
      });
      if (data.name && data.name !== name) {
        useLastDomainStore.getState().setLastDomain(data.name);
        void navigate({
          to: "/dominios/$domain/configuracion",
          params: { domain: data.name },
          replace: true,
        });
      }
    },
    onError: (error) => {
      const message = getMutationErrorMessage({
        error,
        fallback: "No se pudo guardar el dominio",
      });
      // A taken name is the name field's problem: show it there
      if (getApiErrorKind(error) === "name_taken") {
        setError("name", { message: message.description });
        return;
      }
      setSubmitError(message);
    },
  });

  const onSubmit = handleSubmit((values) => {
    clearSubmitError();
    update.mutate({
      name: values.name,
      description: values.description || undefined,
    });
  });

  return (
    <Card>
      <CardTitle component="h2">Nombre y descripción</CardTitle>
      <CardBody>
        <Form id={formId} onSubmit={onSubmit} maxWidth="600px">
          <FormSubmitError error={submitError} />
          <ControlledTextField
            control={control}
            name="name"
            label="Nombre"
            isRequired
            autoComplete="off"
            helperText={`${DOMAIN_NAME_HELPER} Si lo cambias, cambian las direcciones del dominio: los enlaces y marcadores con el nombre anterior dejan de funcionar.`}
          />
          <ControlledTextField
            control={control}
            name="description"
            label="Descripción"
            helperText="Opcional."
          />
          <ActionGroup>
            <GatedButton
              type="submit"
              form={formId}
              isLoading={update.isPending}
              isDisabled={update.isPending}
              {...disabledProps("xhandler.change_domain")}
            >
              Guardar dominio
            </GatedButton>
          </ActionGroup>
        </Form>
      </CardBody>
    </Card>
  );
};

/** The notification address, loaded first so the form starts with it. */
const NotificationEmailCard: React.FC = () => {
  const { data, isLoading, error } = useNotificationSettingsQuery();

  const body = (() => {
    if (isLoading)
      return <Spinner aria-label="Cargando correo de notificaciones" />;
    if (error || !data) {
      const message = getMutationErrorMessage({
        error,
        fallback: "No se pudo cargar el correo de notificaciones",
      });
      return (
        <Alert variant="danger" isInline title={message.title}>
          {message.description}
        </Alert>
      );
    }
    return <NotificationEmailForm current={data.notification_email ?? ""} />;
  })();

  return (
    <Card>
      <CardTitle component="h2">Correo de notificaciones</CardTitle>
      <CardBody>{body}</CardBody>
    </Card>
  );
};

const NotificationEmailForm: React.FC<{ current: string }> = ({ current }) => {
  const formId = useId();
  const { addNotification } = useNotifications();
  const { disabledProps } = useDomainPermissions();
  const { submitError, setSubmitError, clearSubmitError } = useSubmitError();
  const { control, handleSubmit } = useForm({
    resolver: yupResolver(notificationEmailSchema),
    defaultValues: { notification_email: current },
    mode: "onTouched",
  });

  const save = useNotificationSettingsMutation({
    onSuccess: (data) =>
      addNotification({
        variant: "success",
        title: data.notification_email
          ? `Los avisos llegarán a ${data.notification_email}`
          : "Se quitó el correo de notificaciones",
      }),
    onError: (error) =>
      setSubmitError(
        getMutationErrorMessage({
          error,
          fallback: "No se pudo guardar el correo de notificaciones",
        }),
      ),
  });

  const onSubmit = handleSubmit(({ notification_email }) => {
    clearSubmitError();
    save.mutate({ notification_email: notification_email ?? "" });
  });

  return (
    <Form id={formId} onSubmit={onSubmit} maxWidth="600px">
      <FormSubmitError error={submitError} />
      <ControlledTextField
        control={control}
        name="notification_email"
        label="Correo"
        type="email"
        helperText="Déjalo vacío para quitarlo."
      />
      <ActionGroup>
        <GatedButton
          type="submit"
          form={formId}
          isLoading={save.isPending}
          isDisabled={save.isPending}
          {...disabledProps("xhandler.change_notification")}
        >
          Guardar
        </GatedButton>
      </ActionGroup>
    </Form>
  );
};
