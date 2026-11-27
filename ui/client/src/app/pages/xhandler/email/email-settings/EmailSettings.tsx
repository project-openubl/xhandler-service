import type React from "react";

import {
  Card,
  CardBody,
  CardTitle,
  Content,
  ContentVariants,
  PageSection,
  Stack,
  StackItem,
} from "@patternfly/react-core";

import { DocumentTitle } from "@app/components/DocumentTitle";
import { DomainContextSelector } from "@app/components/DomainContextSelector";
import { PersistentStateScopeProvider } from "@app/context/PersistentStateScope/PersistentStateScopeProvider";

import { EmailSuppressionTable } from "./components/EmailSuppressionTable";
import { SenderDomainTable } from "./components/SenderDomainTable";

/** The domain's email setup: sender domains and the addresses mail no longer goes to. */
export const EmailSettings: React.FC = () => (
  <>
    <DocumentTitle title="Correo" />
    <DomainContextSelector />
    <PageSection>
      <Content component={ContentVariants.h1}>Correo</Content>
      <Content component={ContentVariants.p}>
        Los dominios de correo con los que se envían los comprobantes por correo
        y las direcciones a las que ya no se envía.
      </Content>
    </PageSection>
    <PageSection>
      <Stack hasGutter>
        <StackItem>
          <Card>
            <CardTitle component="h2">Dominios remitentes</CardTitle>
            <CardBody>
              {/* Two lists on one screen: each keeps its page under its own prefix. */}
              <PersistentStateScopeProvider prefix="dominios">
                <SenderDomainTable />
              </PersistentStateScopeProvider>
            </CardBody>
          </Card>
        </StackItem>
        <StackItem>
          <Card>
            <CardTitle component="h2">Direcciones suprimidas</CardTitle>
            <CardBody>
              <PersistentStateScopeProvider prefix="supresiones">
                <EmailSuppressionTable />
              </PersistentStateScopeProvider>
            </CardBody>
          </Card>
        </StackItem>
      </Stack>
    </PageSection>
  </>
);
