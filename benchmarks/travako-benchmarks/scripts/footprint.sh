#!/usr/bin/env bash
# Design section 13 footprint rows: jars, POMs, main Kotlin lines of code, core dependencies.
# Run from anywhere; it only reads files (the dependency tree needs the reactor built once).
set -euo pipefail
root="$(cd "$(dirname "$0")/../../.." && pwd)"
cd "$root"

# The eight jars of the reactor (design section 4.1). The test kit (the contract suite and the in-memory store) is
# test support, so it is also shown apart.
jars=(travako-protocol travako-core/travako-core-store travako-core/travako-core-store-memory travako-core/travako-core-tck travako-core/travako-core-store-exposed
      travako-engine travako-starter/travako-starter-spring travako-liquibase)
aggregators=(travako-core travako-starter)

echo "Jars (each directory must have a pom.xml and src/main/kotlin):"
total=0
kit=0
for dir in "${jars[@]}"; do
  if [ ! -f "$dir/pom.xml" ] || [ ! -d "$dir/src/main/kotlin" ]; then
    echo "  MISSING: $dir" >&2
    exit 1
  fi
  n=$(find "$dir/src/main/kotlin" -name '*.kt' -print0 | xargs -0 cat | grep -cv '^[[:space:]]*$' || true)
  printf '  %-50s %6s lines\n' "$dir" "$n"
  total=$((total + n))
  case "$dir" in *-tck|*-store-memory) kit=$((kit + n)) ;; esac
done
echo "  jars: ${#jars[@]}"
echo "  main LOC, all jars:             $total"
echo "  main LOC, without the test kit: $((total - kit))   (design target: about 3,000)"

echo "POMs of the reactor:"
echo "  jars ${#jars[@]} + aggregators ${#aggregators[@]} + root 1 = $((${#jars[@]} + ${#aggregators[@]} + 1))"
for dir in "${aggregators[@]}"; do [ -f "$dir/pom.xml" ] || { echo "  MISSING: $dir" >&2; exit 1; }; done
echo "Other pom.xml files, not in the reactor:"
find . -name pom.xml -not -path '*/target/*' -not -path './pom.xml' | sort | while read -r pom; do
  dir="$(dirname "$pom" | sed 's#^\./##')"
  known=0
  for j in "${jars[@]}" "${aggregators[@]}"; do [ "$dir" = "$j" ] && known=1; done
  [ "$known" = 1 ] || echo "  $dir"
done

echo "Core dependencies: run  mvn -q dependency:tree -pl travako-engine -DoutputType=text"
echo "  expected: travako-protocol, travako-core-store, kotlin-stdlib, slf4j-api (design section 13)."
