import type React from "react";
import { useState } from "react";

import { Link, useLocation, useMatchRoute } from "@tanstack/react-router";

import { Nav, NavExpandable, NavItem, NavList } from "@patternfly/react-core";

import { useApiStatus } from "@app/hooks/useApiStatus";
import { useAuth } from "@app/hooks/useAuth";
import { useGlobalPermissions } from "@app/hooks/useGlobalPermissions";
import { usePlatformRoles } from "@app/hooks/usePlatformRoles";
import { useSelectedDomain } from "@app/hooks/useSelectedDomain";
import { useMyDomainsQuery } from "@app/queries/xhandler/domains";
import { useLastDomainStore } from "@app/stores/useLastDomainStore";

interface INavAppProps {
  onSelect: () => void;
}

/** Top-level URL segment → sidebar group (ADR 0001, 0002). */
const GROUP_OF_SEGMENT: Record<string, string> = {
  dominios: "comprobantes",
  estado: "comprobantes",
  plataforma: "plataforma",
  administracion: "administracion",
  padron: "padron",
  perfil: "cuenta",
};

interface IUnavailableItemProps {
  isLoading: boolean;
}

/** Stands in for a product's pages while its backend doesn't answer its status. */
const UnavailableItem: React.FC<IUnavailableItemProps> = ({ isLoading }) => (
  <NavItem preventDefault component="button" isActive={false} disabled>
    {isLoading ? "Comprobando el servicio…" : "Servicio no disponible"}
  </NavItem>
);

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
  // or the only one.
  const selectedDomain = useSelectedDomain();
  const lastDomain = useLastDomainStore((state) => state.lastDomain);
  // Only with a session: a 404 page outside the private routes renders this shell without one.
  const { data: domains } = useMyDomainsQuery({
    options: { enabled: xhandler.isAvailable && auth.isAuthenticated() },
  });
  const domain =
    selectedDomain ||
    domains?.find((item) => item.name === lastDomain)?.name ||
    (domains?.length === 1 ? (domains[0].name ?? "") : "");

  // Company pages (U4) carry the company in the URL; their links show only there.
  const companyMatch = matchRoute({
    to: "/dominios/$domain/empresas/$companyId",
    fuzzy: true,
  });
  const companyId = companyMatch ? companyMatch.companyId : "";
  const companyLinks = [
    { to: "/dominios/$domain/empresas/$companyId/pse", label: "PSE" },
    { to: "/dominios/$domain/empresas/$companyId/sire", label: "SIRE" },
    {
      to: "/dominios/$domain/empresas/$companyId/conformidad",
      label: "Facturas negociables",
    },
    // Documents and data (U1b)
    {
      to: "/dominios/$domain/empresas/$companyId/recepciones",
      label: "Recepciones",
    },
    {
      to: "/dominios/$domain/empresas/$companyId/catalogos",
      label: "Catálogos",
    },
    {
      to: "/dominios/$domain/empresas/$companyId/reportes",
      label: "Reportes",
    },
    {
      to: "/dominios/$domain/empresas/$companyId/adaptadores",
      label: "Tokens de adaptadores",
    },
  ] as const;
  // Domain administration (U1a), after the domain's companies and jobs.
  const domainLinks = [
    { to: "/dominios/$domain/documentos", label: "Comprobantes" },
    { to: "/dominios/$domain/borradores", label: "Emisión manual" },
    { to: "/dominios/$domain/acceso", label: "Acceso" },
    { to: "/dominios/$domain/webhooks", label: "Webhooks" },
    { to: "/dominios/$domain/notificaciones", label: "Notificaciones" },
    { to: "/dominios/$domain/configuracion", label: "Configuración" },
    // Documents and data (U1b)
    { to: "/dominios/$domain/correo", label: "Correo" },
    { to: "/dominios/$domain/exportaciones", label: "Exportaciones" },
  ] as const;

  // Platform console (ADR 0012): only for platform admins, while xhandler answers.
  const platformLinks = [
    { to: "/plataforma/dominios", label: "Dominios" },
    { to: "/plataforma/envios", label: "Envío a SUNAT" },
    { to: "/plataforma/pse", label: "PSE" },
    { to: "/plataforma/sire", label: "SIRE" },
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

  const group = useLocation({
    select: (location) =>
      GROUP_OF_SEGMENT[location.pathname.split("/")[1]] ?? "inicio",
  });
  // The current page's group opens on load and whenever navigation enters another group.
  const [expandedGroups, setExpandedGroups] = useState<Record<string, boolean>>(
    () => ({ [group]: true, comprobantes: true, padron: true }),
  );
  const [openedGroup, setOpenedGroup] = useState(group);
  if (openedGroup !== group) {
    setOpenedGroup(group);
    setExpandedGroups((prev) => ({ ...prev, [group]: true }));
  }
  const groupProps = (id: string) => ({
    isActive: group === id,
    isExpanded: !!expandedGroups[id],
    onExpand: (_event: React.MouseEvent, isExpanded: boolean) =>
      setExpandedGroups((prev) => ({ ...prev, [id]: isExpanded })),
  });

  return (
    <Nav id="nav-sidebar" aria-label="Navegación" onSelect={onSelect}>
      <NavList>
        <NavItem isActive={!!matchRoute({ to: "/" })}>
          <Link to="/">Inicio</Link>
        </NavItem>

        <NavExpandable
          title="Comprobantes electrónicos"
          {...groupProps("comprobantes")}
        >
          {xhandler.isAvailable ? (
            <>
              <NavItem
                isActive={!!matchRoute({ to: "/dominios", fuzzy: false })}
              >
                <Link to="/dominios">Dominios</Link>
              </NavItem>
              {domain ? (
                <>
                  <NavItem
                    isActive={
                      !!matchRoute({
                        to: "/dominios/$domain/empresas",
                        params: { domain },
                        fuzzy: true,
                      })
                    }
                  >
                    <Link to="/dominios/$domain/empresas" params={{ domain }}>
                      Empresas
                    </Link>
                  </NavItem>
                  <NavItem
                    isActive={
                      !!matchRoute({
                        to: "/dominios/$domain/trabajos",
                        params: { domain },
                        fuzzy: true,
                      })
                    }
                  >
                    <Link to="/dominios/$domain/trabajos" params={{ domain }}>
                      Trabajos
                    </Link>
                  </NavItem>
                  {domainLinks.map(({ to, label }) => (
                    <NavItem
                      key={to}
                      isActive={
                        !!matchRoute({ to, params: { domain }, fuzzy: true })
                      }
                    >
                      <Link to={to} params={{ domain }}>
                        {label}
                      </Link>
                    </NavItem>
                  ))}
                </>
              ) : null}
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
              <NavItem isActive={!!matchRoute({ to: "/estado" })}>
                <Link to="/estado">Estado del servicio</Link>
              </NavItem>
            </>
          ) : (
            <UnavailableItem isLoading={xhandler.isLoading} />
          )}
        </NavExpandable>

        {xhandler.isAvailable && platformRoles.has("platform-admin") ? (
          <NavExpandable title="Plataforma" {...groupProps("plataforma")}>
            {platformLinks.map(({ to, label }) => (
              <NavItem key={to} isActive={!!matchRoute({ to, fuzzy: true })}>
                <Link to={to}>{label}</Link>
              </NavItem>
            ))}
          </NavExpandable>
        ) : null}

        {xhandler.isAvailable && iam.canAdminister ? (
          <NavExpandable
            title="Administración"
            {...groupProps("administracion")}
          >
            {adminLinks
              .filter(({ permission }) => iam.can(permission))
              .map(({ to, label }) => (
                <NavItem key={to} isActive={!!matchRoute({ to, fuzzy: true })}>
                  <Link to={to}>{label}</Link>
                </NavItem>
              ))}
          </NavExpandable>
        ) : null}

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
