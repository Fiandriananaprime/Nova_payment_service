# MVola Java client distribution

The supplied MVola Merchant Pay SDK will be distributed as a private Maven artifact through GitHub Packages.

Coordinates:

```xml
<dependency>
  <groupId>org.wso2</groupId>
  <artifactId>org.wso2.client.MVOLA-Merchant-Pay-API</artifactId>
  <version>1.0.0</version>
</dependency>
```

## Publish it once

Add the original binary at exactly:

`vendor/mvola/org.wso2.client.MVOLA-Merchant-Pay-API-1.0.0.jar`

Commit it together with this POM to `dev`. The `Publish MVola Java client to GitHub Packages` workflow verifies the JAR contains the generated `DefaultApi` class and publishes version `1.0.0`.

The binary has not yet been added by this change; the GitHub text-file editor cannot upload binary JAR content. It must be committed as a real binary file through a Git client or GitHub's web upload.

## Developer access

1. After publication, grant the required backend repositories **Read** access in the package settings.
2. Each developer needs a GitHub Personal Access Token (classic) with `read:packages`, plus access to the private package.
3. Add this to `~/.m2/settings.xml` (Windows: `%USERPROFILE%\.m2\settings.xml`):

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

Never commit the token or settings file.

## Consumer Maven configuration

After publication, add this repository and dependency to each consumer's `pom.xml`:

```xml
<repositories>
  <repository>
    <id>github</id>
    <url>https://maven.pkg.github.com/Fiandriananaprime/Nova_payment_service</url>
  </repository>
</repositories>
<dependencies>
  <dependency>
    <groupId>org.wso2</groupId>
    <artifactId>org.wso2.client.MVOLA-Merchant-Pay-API</artifactId>
    <version>1.0.0</version>
  </dependency>
</dependencies>
```

CI workflows need `packages: read` and Maven credentials with server id `github`. Grant the consuming repository access to the package in package settings.

## Provenance

The embedded POM calls this an OpenAPI-generated Java client and declares Unlicense. Confirm the supplier's redistribution terms before making it available beyond the private NovaMarket team. Publishing the artifact does not itself integrate the SDK into `MvolaProviderClient`; that requires a separate API-contract review and tests.
