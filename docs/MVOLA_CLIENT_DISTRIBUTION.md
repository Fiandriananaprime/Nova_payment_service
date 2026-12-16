# MVola generated Java client distribution

The supplied binary is distributed as a private Maven package so authorized NovaMarket developers and GitHub Actions workflows can consume the same artifact.

## Artifact

- Group: `org.wso2`
- Artifact: `org.wso2.client.MVOLA-Merchant-Pay-API`
- Version: `1.0.0`
- Registry: `https://maven.pkg.github.com/Fiandriananaprime/Nova_payment_service`

## One-time publisher step

Place the original supplied file at:

```
vendor/mvola/org.wso2.client.MVOLA-Merchant-Pay-API-1.0.0.jar
```

Commit that binary and `vendor/mvola/pom.xml` to `dev`. The `Publish MVola Maven client` workflow validates the expected generated API class and publishes the artifact using the repository-scoped `GITHUB_TOKEN`.

The binary is not embedded as base64 in source control: it still needs to be added to the repository as an actual binary file. Do not rebuild or modify the supplied JAR unless the provider's API specification and generation settings are available.

## Developer access

1. In GitHub, open the published package under Packages.
2. In package settings, grant **Read** access to every backend repository that consumes it (or to an appropriate team).
3. Each developer creates a classic GitHub Personal Access Token with `read:packages` and access to the private package/repository.
4. Add this server entry to `~/.m2/settings.xml` (Windows: `%USERPROFILE%\.m2\settings.xml`):

```xml
<settings>
  <servers>
    <server>
      <id>github</id>
      <username>YOUR_GITHUB_USERNAME</username>
      <password>YOUR_CLASSIC_PAT</password>
    </server>
  </servers>
</settings>
```

Never commit the token or settings file.

## Maven dependency

After publication, add this repository and dependency to a consumer's `pom.xml`:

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

## CI access

Grant package read access to each consuming repository's GitHub Actions. Each consumer workflow must request `packages: read` and authenticate Maven with `GITHUB_TOKEN` using server id `github`.

## Important

The embedded Maven metadata identifies this as an OpenAPI-generated Java client and declares an Unlicense. Verify the binary's provenance and redistribution terms with the original supplier before distributing it beyond the private NovaMarket organization.
