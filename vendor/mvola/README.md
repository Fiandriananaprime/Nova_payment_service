# MVola Java client distribution

The supplied MVola Merchant Pay SDK is distributed as a private Maven artifact through GitHub Packages.

Coordinates:

```xml
<dependency>
  <groupId>org.wso2</groupId>
  <artifactId>org.wso2.client.MVOLA-Merchant-Pay-API</artifactId>
  <version>1.0.0</version>
</dependency>
```

## Publish it once

The binary is intentionally not committed by this setup step. Add the supplied file to this repository at exactly:

`vendor/mvola/org.wso2.client.MVOLA-Merchant-Pay-API-1.0.0.jar`

Keep the accompanying `vendor/mvola/pom.xml`. Push the change to `dev`; the `Publish MVola Java client to GitHub Packages` workflow will publish version `1.0.0`.

## Developer access

Each developer needs:
- membership/access to the private `Nova_payment_service` repository and its GitHub Packages package;
- a GitHub Personal Access Token (classic) with `read:packages`, authorized for the organization if SSO is enabled.

Add this server entry to `~/.m2/settings.xml` (Windows: `%USERPROFILE%\.m2\settings.xml`):

```xml
<settings>
  <servers>
    <server>
      <id>github</id>
      <username>YOUR_GITHUB_USERNAME</username>
      <password>YOUR_GITHUB_TOKEN</password>
    </server>
  </servers>
</settings>
```

Do not commit this file or the token. Once the package is published, add the dependency above to the consuming Maven project's `pom.xml`. Maven will resolve it from:

`https://maven.pkg.github.com/Fiandriananaprime/Nova_payment_service`

For GitHub Actions in another repository, grant that repository read access to the package, then configure Maven credentials using a token with `read:packages` (or a suitably scoped organization token). Do not put credentials in source control.

## Important

- The JAR currently contains generated OpenAPI client classes and is Java 8 bytecode compatible.
- Its embedded POM declares the runtime dependencies; the companion POM preserves those dependencies for Maven consumers.
- The embedded POM labels the license as Unlicense, but that generated metadata alone does not establish MVola/WSO2 redistribution rights. Confirm the provider's SDK redistribution terms before making the package available beyond the authorized NovaMarket team.
- This only publishes the SDK. It does not switch `MvolaProviderClient` to the SDK; that integration needs a separate API-contract review and tests.
