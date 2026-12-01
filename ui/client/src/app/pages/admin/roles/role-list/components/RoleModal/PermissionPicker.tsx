import type React from "react";
import { useState } from "react";

import {
  Checkbox,
  Content,
  ContentVariants,
  SearchInput,
  Stack,
  StackItem,
} from "@patternfly/react-core";

import type { PermissionView } from "@app/client/xhandler";

interface IPermissionPickerProps {
  id: string;
  /** Every permission a role can hold (`GET /permissions`). */
  permissions: PermissionView[];
  value: string[];
  onChange: (value: string[]) => void;
  isDisabled?: boolean;
}

/** The models permissions are about (their content type), in the order the picker groups them. */
const MODELS: { model: string; title: string }[] = [
  { model: "domain", title: "Dominios" },
  { model: "company", title: "Empresas" },
  { model: "document", title: "Comprobantes" },
  { model: "draft", title: "Borradores" },
  { model: "report", title: "Reportes" },
  { model: "reception", title: "Recepciones" },
  { model: "sire", title: "SIRE" },
  { model: "catalog", title: "Catálogos" },
  { model: "webhook", title: "Webhooks" },
  { model: "senderdomain", title: "Dominios de envío" },
  { model: "emailsuppression", title: "Supresión de correo" },
  { model: "notification", title: "Avisos" },
  { model: "task", title: "Tareas" },
  { model: "group", title: "Grupos" },
];

/**
 * Picks a role's permissions from the catalog, grouped by model and searchable by codename or
 * description (pulp-ui-2 has a free-text input: pulpcore lists no permissions).
 */
export const PermissionPicker: React.FC<IPermissionPickerProps> = ({
  id,
  permissions,
  value,
  onChange,
  isDisabled,
}) => {
  const [search, setSearch] = useState("");
  const query = search.trim().toLowerCase();
  const selected = new Set(value);
  const toggle = (codename: string, isChecked: boolean) =>
    onChange(
      isChecked
        ? [...value, codename]
        : value.filter((item) => item !== codename),
    );

  return (
    <Stack hasGutter>
      <StackItem>
        <SearchInput
          aria-label="Buscar permiso"
          placeholder="Buscar permiso"
          value={search}
          onChange={(_event, next) => setSearch(next)}
          onClear={() => setSearch("")}
        />
      </StackItem>
      <StackItem>
        <Content component={ContentVariants.small}>
          {value.length === 1
            ? "1 permiso elegido"
            : `${value.length} permisos elegidos`}
        </Content>
      </StackItem>
      {MODELS.map(({ model, title }) => {
        const shown = permissions.filter(
          (permission) =>
            permission.content_type === model &&
            (!query ||
              permission.codename.toLowerCase().includes(query) ||
              permission.description.toLowerCase().includes(query)),
        );
        if (shown.length === 0) return null;
        return (
          <StackItem key={model}>
            <Content component={ContentVariants.h4}>{title}</Content>
            {shown.map((permission) => (
              <Checkbox
                key={permission.codename}
                id={`${id}-${permission.codename}`}
                label={permission.codename}
                description={permission.description}
                isChecked={selected.has(permission.codename)}
                isDisabled={isDisabled}
                onChange={(_event, isChecked) =>
                  toggle(permission.codename, isChecked)
                }
              />
            ))}
          </StackItem>
        );
      })}
    </Stack>
  );
};
