import type React from "react";

import {
  DescriptionList,
  DescriptionListDescription,
  DescriptionListGroup,
  DescriptionListTerm,
} from "@patternfly/react-core";

import type { Domain } from "@app/client/xhandler";
import {
  hiddenFieldsSet,
  isStorageClass,
  STORAGE_BACKEND_BY_CLASS,
  storageClassLabel,
} from "@app/utils/storageBackends";

interface IDomainStorageDetailsProps {
  domain: Domain;
}

/** Where the domain keeps its files (pulpcore's storage_class and storage_settings); secrets only as set or not. */
export const DomainStorageDetails: React.FC<IDomainStorageDetailsProps> = ({
  domain,
}) => {
  const settings = (domain.storage_settings ?? {}) as Record<string, unknown>;
  const set = hiddenFieldsSet(settings);
  const backend =
    domain.storage_class && isStorageClass(domain.storage_class)
      ? STORAGE_BACKEND_BY_CLASS[domain.storage_class]
      : null;
  const fields: { term: string; value: string }[] = [
    { term: "Almacenamiento", value: storageClassLabel(domain.storage_class) },
    ...(backend?.settingsFields ?? []).map((field) => ({
      term: field.label,
      value: field.isSecret
        ? set.has(field.key)
          ? "Guardado"
          : "Sin valor"
        : settings[field.key] === null ||
            settings[field.key] === undefined ||
            settings[field.key] === ""
          ? "-"
          : String(settings[field.key]),
    })),
    {
      term: "Descargas",
      value: domain.redirect_to_object_storage
        ? "Directo del almacenamiento de objetos, con un enlace temporal"
        : "A través de la plataforma",
    },
  ];

  return (
    <DescriptionList
      aria-label={`Almacenamiento de ${domain.name ?? "el dominio"}`}
      isCompact
      isHorizontal
    >
      {fields.map(({ term, value }) => (
        <DescriptionListGroup key={term}>
          <DescriptionListTerm>{term}</DescriptionListTerm>
          <DescriptionListDescription>{value}</DescriptionListDescription>
        </DescriptionListGroup>
      ))}
    </DescriptionList>
  );
};
