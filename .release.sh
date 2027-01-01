#!/bin/bash

# Publishes the given version and writes it into the README
# Usage: ./.release.sh <version>

set -e

# Check if version argument is provided
if [ $# -eq 0 ]; then
    echo "Error: No version specified"
    echo "Usage: $0 <version>"
    echo "Example: $0 4.0.0"
    exit 1
fi

VERSION="$1"

echo "Releasing version: $VERSION"

# The POMs keep ${revision}; the version is passed to the build, so nothing in them is edited or committed.
# The release-sign-artifacts profile (performRelease) signs at verify, after the POMs are flattened.
# Secrets stay off the command line: settings.xml reads CENTRAL_USERNAME and CENTRAL_TOKEN from the environment.
# The workflow's verify job has already run the tests.
MAVEN_GPG_PASSPHRASE="$GPG_PASSPHRASE" mvn -q -DperformRelease=true \
          -Drevision="$VERSION" \
          -DskipTests \
          dokka:javadocJar deploy

# Show the released version in the README
sed -i -E "s|(<arkitik.travako.version>)[^<]*|\1${VERSION}|" README.md

# Create release artifacts directory and collect ZIP files
echo "Collecting release artifacts..."
mkdir -p release-artifacts
find . -type f -path "*/target/*.zip" -exec cp {} release-artifacts/ \;

# Stop here if there is nothing to attach to the GitHub release
ls release-artifacts/*.zip > /dev/null
