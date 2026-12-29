#!/usr/bin/env bash
# Prints the test classes of one part of a tier, one path a line, for Surefire's includesFile (W-869).
# The parts deal out every test file by name, so together they hold each once; the profile's tags still choose the tier.
# Usage: test-part.sh PART PARTS, from the repository's root
set -euo pipefail
part=$1
parts=$2
(cd src/test/java && find . -name '*Test.java') | sed 's#^\./##' | LC_ALL=C sort \
    | awk -v part="$part" -v parts="$parts" 'NR % parts == part % parts'
