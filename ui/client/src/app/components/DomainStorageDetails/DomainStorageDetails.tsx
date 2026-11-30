import type React from "react";

import {
  DescriptionList,
  DescriptionListDescription,
  DescriptionListGroup,
  DescriptionListTerm,
} from "@patternfly/react-core";

import type { Domain } from "@app/client/xhandler";

interface IDomainStorageDetailsProps {
  domain: Domain;
}

/** Where the domain keeps its files (pulpcore's storage_class and storage_settings); never its keys. */
export const DomainStorageDetails: React.FC<IDomainStorageDetailsProps> = ({
  domain,
}) => {
  const settings = domain.storage_settings;
  const isS3 = domain.storage_class === "s3" && !!settings;
  const fields: { term: string; value: string }[] = isS3
    ? [
        { term: "Almacenamiento", value: "Bucket S3 propio" },
        { term: "Servicio S3", value: settings.endpoint || "-" },
        { term: "Bucket", value: settings.bucket || "-" },
        { term: "Región", value: settings.region || "-" },
        {
          term: "Credenciales",
          value: settings.has_credentials ? "Guardadas" : "Sin credenciales",
        },
        {
          term: "Descargas",
          value: domain.redirect_to_object_storage
            ? "Directo del bucket, con un enlace temporal"
            : "A través de la plataforma",
        },
      ]
    : [
        { term: "Almacenamiento", value: "El de la instalación" },
        { term: "Descargas", value: "A través de la plataforma" },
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
