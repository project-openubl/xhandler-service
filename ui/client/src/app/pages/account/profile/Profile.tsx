import type React from "react";

import {
  Button,
  Card,
  CardBody,
  CardTitle,
  Content,
  ContentVariants,
  DescriptionList,
  DescriptionListDescription,
  DescriptionListGroup,
  DescriptionListTerm,
  Gallery,
  Label,
  LabelGroup,
  PageSection,
  Skeleton,
} from "@patternfly/react-core";
import ExternalLinkAltIcon from "@patternfly/react-icons/dist/esm/icons/external-link-alt-icon";

import { DocumentTitle } from "@app/components/DocumentTitle";
import { DROPDOWN_PAGE_SIZE } from "@app/constants";
import { useApiStatus } from "@app/hooks/useApiStatus";
import { useAuth } from "@app/hooks/useAuth";
import { OIDC_ACCOUNT_URL } from "@app/oidc";
import { useWhoamiQuery } from "@app/queries/searchpe/whoami";
import { useDomainsListQuery } from "@app/queries/xhandler/domains";

/**
 * Who the user is to each backend. Users live in Keycloak, so name, password and 2FA change in
 * its account console (ADR 0004).
 */
export const Profile: React.FC = () => {
  const auth = useAuth();
  const { xhandler, searchpe } = useApiStatus();
  const whoami = useWhoamiQuery();
  // A preview of the user's first domains by name; Dominios lists them all
  const domains = useDomainsListQuery({
    params: { limit: DROPDOWN_PAGE_SIZE, offset: 0, ordering: "name" },
    options: { enabled: xhandler.isAvailable },
  });

  return (
    <>
      <DocumentTitle title="Mi perfil" />
      <PageSection>
        <Content component={ContentVariants.h1}>Mi perfil</Content>
        <Content component={ContentVariants.p}>
          Tu cuenta es la del inicio de sesión único de Openubl.
        </Content>
      </PageSection>
      <PageSection>
        <Gallery hasGutter minWidths={{ default: "100%", lg: "420px" }}>
          <Card>
            <CardTitle component="h2">Cuenta</CardTitle>
            <CardBody>
              <DescriptionList>
                <DescriptionListGroup>
                  <DescriptionListTerm>Usuario</DescriptionListTerm>
                  <DescriptionListDescription>
                    {auth.user?.username ?? "-"}
                  </DescriptionListDescription>
                </DescriptionListGroup>
                <DescriptionListGroup>
                  <DescriptionListTerm>Datos y seguridad</DescriptionListTerm>
                  <DescriptionListDescription>
                    <Button
                      component="a"
                      href={OIDC_ACCOUNT_URL}
                      target="_blank"
                      rel="noopener noreferrer"
                      variant="link"
                      isInline
                      icon={<ExternalLinkAltIcon />}
                      iconPosition="end"
                    >
                      Gestionar mi cuenta
                    </Button>
                  </DescriptionListDescription>
                </DescriptionListGroup>
              </DescriptionList>
            </CardBody>
          </Card>

          {searchpe.isEnabled ? (
            <Card>
              <CardTitle component="h2">Padrón RUC (searchpe)</CardTitle>
              <CardBody>
                <DescriptionList>
                  <DescriptionListGroup>
                    <DescriptionListTerm>Permisos</DescriptionListTerm>
                    <DescriptionListDescription>
                      {whoami.isLoading ? (
                        <Skeleton screenreaderText="Cargando permisos" />
                      ) : whoami.error ? (
                        "No se pudieron cargar tus permisos."
                      ) : (whoami.data?.permissions ?? []).length > 0 ? (
                        <LabelGroup aria-label="Permisos en searchpe">
                          {(whoami.data?.permissions ?? []).map(
                            (permission) => (
                              <Label key={permission} isCompact>
                                {permission}
                              </Label>
                            ),
                          )}
                        </LabelGroup>
                      ) : (
                        "Sin permisos"
                      )}
                    </DescriptionListDescription>
                  </DescriptionListGroup>
                </DescriptionList>
              </CardBody>
            </Card>
          ) : null}

          <Card>
            <CardTitle component="h2">
              Comprobantes electrónicos (xhandler)
            </CardTitle>
            <CardBody>
              <DescriptionList>
                <DescriptionListGroup>
                  <DescriptionListTerm>Dominios</DescriptionListTerm>
                  <DescriptionListDescription>
                    {domains.isLoading ? (
                      <Skeleton screenreaderText="Cargando dominios" />
                    ) : domains.error || !xhandler.isAvailable ? (
                      "No se pudieron cargar tus dominios."
                    ) : (domains.data?.results ?? []).length > 0 ? (
                      <LabelGroup aria-label="Dominios" numLabels={5}>
                        {(domains.data?.results ?? []).map((domain) => (
                          <Label key={domain.xh_href} isCompact>
                            {domain.name}
                          </Label>
                        ))}
                      </LabelGroup>
                    ) : (
                      "Aún no perteneces a ningún dominio."
                    )}
                  </DescriptionListDescription>
                </DescriptionListGroup>
              </DescriptionList>
            </CardBody>
          </Card>
        </Gallery>
      </PageSection>
    </>
  );
};
