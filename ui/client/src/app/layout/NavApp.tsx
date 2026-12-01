import type React from "react";
import { useState } from "react";

import { Link, useLocation, useMatchRoute } from "@tanstack/react-router";

import { Nav, NavExpandable, NavItem, NavList } from "@patternfly/react-core";

import { DEFAULT_DOMAIN, DROPDOWN_PAGE_SIZE } from "@app/constants";
import { useApiStatus } from "@app/hooks/useApiStatus";
import { useAuth } from "@app/hooks/useAuth";
import { useDomainsEnabled } from "@app/hooks/useDomainsEnabled";
import { useGlobalPermissions } from "@app/hooks/useGlobalPermissions";
import { usePlatformRoles } from "@app/hooks/usePlatformRoles";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";
import {
  isDomainDeleting,
  useDomainsListQuery,
} from "@app/queries/xhandler/domains";
import { useLastDomainStore } from "@app/stores/useLastDomainStore";

import { type NavGroup, navGroupOf } from "./navGroup";

interface INavAppProps {
  onSelect: () => void;
}

interface IUnavailableItemProps {
  isLoading: boolean;
}

/** Stands in for a product's pages while its backend doesn't answer its status. */
const UnavailableItem: React.FC<IUnavailableItemProps> = ({ isLoading }) => (
  <NavItem preventDefault component="button" isActive={false} disabled>
    {isLoading ? "Comprobando el servicio…" : "Servicio no disponible"}
  </NavItem>
);

// Domain pages by group (ADR 0002): they carry the domain in the URL.
const systemLinks = [
  { to: "/dominios/$domain/configuracion", label: "Configuración" },
  { to: "/dominios/$domain/acceso", label: "Acceso" },
  { to: "/dominios/$domain/webhooks", label: "Webhooks" },
  { to: "/dominios/$domain/notificaciones", label: "Notificaciones" },
  { to: "/dominios/$domain/correo", label: "Correo" },
  { to: "/dominios/$domain/exportaciones", label: "Exportaciones" },
] as const;
const documentLinks = [
  { to: "/dominios/$domain/empresas", label: "Empresas" },
  { to: "/dominios/$domain/documentos", label: "Comprobantes" },
  { to: "/dominios/$domain/borradores", label: "Emisión manual" },
] as const;
const monitoringLinks = [
  { to: "/dominios/$domain/trabajos", label: "Trabajos" },
] as const;
type DomainLink = (
  typeof systemLinks | typeof documentLinks | typeof monitoringLinks
)[number];

// Company pages (U4) carry the company in the URL too; their links show only there.
const companyLinks = [
  { to: "/dominios/$domain/empresas/$companyId/pse", label: "PSE" },
  { to: "/dominios/$domain/empresas/$companyId/sire", label: "SIRE" },
  {
    to: "/dominios/$domain/empresas/$companyId/conformidad",
    label: "Facturas negociables",
  },
  {
    to: "/dominios/$domain/empresas/$companyId/recepciones",
    label: "Recepciones",
  },
  {
    to: "/dominios/$domain/empresas/$companyId/catalogos",
    label: "Catálogos",
  },
  { to: "/dominios/$domain/empresas/$companyId/reportes", label: "Reportes" },
  {
    to: "/dominios/$domain/empresas/$companyId/adaptadores",
    label: "Tokens de adaptadores",
  },
] as const;

// Platform console (ADR 0012): named apart from the domain pages they oversee.
const platformLinks = [
  { to: "/plataforma/dominios", label: "Todos los dominios" },
  { to: "/plataforma/envios", label: "Envío a SUNAT" },
  { to: "/plataforma/pse", label: "PSE de la plataforma" },
  { to: "/plataforma/sire", label: "Calendario SIRE" },
] as const;

// Identity and access (ADR 0017): each list for whoever may read it.
const adminLinks = [
  {
    to: "/administracion/usuarios",
    label: "Usuarios",
    permission: "xhandler.view_user",
  },
  {
    to: "/administracion/grupos",
    label: "Grupos",
    permission: "xhandler.view_group",
  },
  {
    to: "/administracion/roles",
    label: "Roles",
    permission: "xhandler.view_role",
  },
] as const;

export const NavApp: React.FC<INavAppProps> = ({ onSelect }) => {
  const matchRoute = useMatchRoute();
  const { xhandler, searchpe } = useApiStatus();
  const auth = useAuth();
  const platformRoles = usePlatformRoles();
  // Administración (ADR 0017): for whoever holds a global identity permission
  const iam = useGlobalPermissions({
    enabled: xhandler.isAvailable && auth.isAuthenticated(),
  });

  // Domain pages carry the domain in the URL; elsewhere the last one opened (if still listed)
  // or the first one by name, so the domain links are always there (ADR 0002).
  // With domains disabled every domain page is the default domain's (pulpcore's)
  const domainsEnabled = useDomainsEnabled();
  const selectedDomain = useSelectedDomain();
  const lastDomain = useLastDomainStore((state) => state.lastDomain);
  // Only with a session (a 404 page outside the private routes renders this shell without one)
  // and only when the URL names no domain.
  const needsFallback =
    domainsEnabled &&
    !selectedDomain &&
    xhandler.isAvailable &&
    auth.isAuthenticated();
  // Whether the last domain opened is still listed: one row or none
  const { data: last } = useDomainsListQuery({
    params: { limit: 1, offset: 0, name: lastDomain ?? "" },
    options: { enabled: needsFallback && !!lastDomain },
  });
  const { data: firstByName } = useDomainsListQuery({
    params: { limit: DROPDOWN_PAGE_SIZE, offset: 0, ordering: "name" },
    options: { enabled: needsFallback },
  });
  // A deleting domain's pages are gone: never a fallback
  const domain = !domainsEnabled
    ? DEFAULT_DOMAIN
    : selectedDomain ||
      last?.results?.find((item) => !isDomainDeleting(item))?.name ||
      firstByName?.results?.find((item) => !isDomainDeleting(item))?.name ||
      "";

  const companyMatch = matchRoute({
    to: "/dominios/$domain/empresas/$companyId",
    fuzzy: true,
  });
  const companyId = companyMatch ? companyMatch.companyId : "";

  const group = useLocation({
    select: (location) => navGroupOf(location.pathname),
  });
  // The current page's group opens on load and whenever navigation enters another group.
  const [expandedGroups, setExpandedGroups] = useState<
    Partial<Record<NavGroup, boolean>>
  >(() => ({ [group]: true }));
  const [openedGroup, setOpenedGroup] = useState(group);
  if (openedGroup !== group) {
    setOpenedGroup(group);
    setExpandedGroups((prev) => ({ ...prev, [group]: true }));
  }
  const groupProps = (id: NavGroup) => ({
    isActive: group === id,
    isExpanded: !!expandedGroups[id],
    onExpand: (_event: React.MouseEvent, isExpanded: boolean) =>
      setExpandedGroups((prev) => ({ ...prev, [id]: isExpanded })),
  });

  const domainItem = ({ to, label }: DomainLink) =>
    domain ? (
      <NavItem
        key={to}
        isActive={!!matchRoute({ to, params: { domain }, fuzzy: true })}
      >
        <Link to={to} params={{ domain }}>
          {label}
        </Link>
      </NavItem>
    ) : (
      // No domain yet: the link stays in place, disabled, until one exists.
      <NavItem
        key={to}
        preventDefault
        component="button"
        isActive={false}
        disabled
      >
        {label}
      </NavItem>
    );

  return (
    <Nav id="nav-sidebar" aria-label="Navegación" onSelect={onSelect}>
      <NavList>
        <NavItem isActive={!!matchRoute({ to: "/" })}>
          <Link to="/">Inicio</Link>
        </NavItem>

        {xhandler.isAvailable ? (
          <>
            <NavExpandable
              title="Gestión del sistema"
              {...groupProps("sistema")}
            >
              {domainsEnabled ? (
                <NavItem
                  isActive={!!matchRoute({ to: "/dominios", fuzzy: false })}
                >
                  <Link to="/dominios">Dominios</Link>
                </NavItem>
              ) : null}
              {systemLinks.map(domainItem)}
            </NavExpandable>

            <NavExpandable
              title="Gestión de comprobantes"
              {...groupProps("comprobantes")}
            >
              {documentLinks.map(domainItem)}
              {domain && companyId
                ? companyLinks.map(({ to, label }) => (
                    <NavItem
                      key={to}
                      isActive={
                        !!matchRoute({
                          to,
                          params: { domain, companyId },
                          fuzzy: true,
                        })
                      }
                    >
                      <Link to={to} params={{ domain, companyId }}>
                        {label}
                      </Link>
                    </NavItem>
                  ))
                : null}
            </NavExpandable>

            <NavExpandable title="Monitoreo" {...groupProps("monitoreo")}>
              {monitoringLinks.map(domainItem)}
              <NavItem isActive={!!matchRoute({ to: "/estado" })}>
                <Link to="/estado">Estado del servicio</Link>
              </NavItem>
            </NavExpandable>

            {iam.canAdminister ? (
              <NavExpandable
                title="Administración"
                {...groupProps("administracion")}
              >
                {adminLinks
                  .filter(({ permission }) => iam.can(permission))
                  .map(({ to, label }) => (
                    <NavItem
                      key={to}
                      isActive={!!matchRoute({ to, fuzzy: true })}
                    >
                      <Link to={to}>{label}</Link>
                    </NavItem>
                  ))}
              </NavExpandable>
            ) : null}

            {platformRoles.has("platform-admin") ? (
              <NavExpandable title="Plataforma" {...groupProps("plataforma")}>
                {platformLinks.map(({ to, label }) => (
                  <NavItem
                    key={to}
                    isActive={!!matchRoute({ to, fuzzy: true })}
                  >
                    <Link to={to}>{label}</Link>
                  </NavItem>
                ))}
              </NavExpandable>
            ) : null}
          </>
        ) : (
          // One group stands in for xhandler's pages while it doesn't answer (ADR 0001).
          <NavExpandable
            title="Comprobantes electrónicos"
            {...groupProps("comprobantes")}
          >
            <UnavailableItem isLoading={xhandler.isLoading} />
          </NavExpandable>
        )}

        {searchpe.isEnabled ? (
          <NavExpandable title="Padrón RUC" {...groupProps("padron")}>
            {searchpe.isAvailable ? (
              <>
                <NavItem
                  isActive={
                    !!matchRoute({ to: "/padron/consulta", fuzzy: true })
                  }
                >
                  <Link to="/padron/consulta">Consulta RUC</Link>
                </NavItem>
                <NavItem
                  isActive={
                    !!matchRoute({ to: "/padron/contribuyentes", fuzzy: true })
                  }
                >
                  <Link to="/padron/contribuyentes">Contribuyentes</Link>
                </NavItem>
                <NavItem
                  isActive={
                    !!matchRoute({ to: "/padron/versiones", fuzzy: true })
                  }
                >
                  <Link to="/padron/versiones">Versiones del padrón</Link>
                </NavItem>
              </>
            ) : (
              <UnavailableItem isLoading={searchpe.isLoading} />
            )}
          </NavExpandable>
        ) : null}

        <NavExpandable title="Cuenta" {...groupProps("cuenta")}>
          <NavItem isActive={!!matchRoute({ to: "/perfil" })}>
            <Link to="/perfil">Mi perfil</Link>
          </NavItem>
        </NavExpandable>
      </NavList>
    </Nav>
  );
};
