#!/usr/bin/env bash
# Usage: check-analysis-reports.sh spotbugs|pmd|checkstyle
# Fails unless every plug-in module of the reactor has a complete report of that analyser and
# no report records an analysis error (spotbugs) or a violation (pmd with cpd, checkstyle).
# A listed module that this script cannot classify, or that lists modules of its own, fails the build as well.
set -euo pipefail

mode=${1:-}
case $mode in
  spotbugs) names='target/spotbugsXml.xml' ;;
  pmd) names='target/pmd.xml target/cpd.xml' ;;
  checkstyle) names='target/checkstyle-result.xml' ;;
  *)
    echo "Usage: $0 spotbugs|pmd|checkstyle" >&2
    exit 2
    ;;
esac

parent=ddk-parent
listed=$(grep -o '<module>' "$parent/pom.xml" | wc -l || true)
seen=0
expected=0
unknown=0
missing=0
reports=()

while IFS= read -r path; do
  seen=$((seen + 1))
  case $path in
    ../*) module=${path#../} ;;
    *) module=$parent/$path ;;
  esac
  packaging=$(sed -nE '/<packaging>/{s|.*<packaging>[[:space:]]*([^<[:space:]]*)[[:space:]]*</packaging>.*|\1|p;q;}' "$module/pom.xml" 2>/dev/null || true)
  case $packaging in
    eclipse-plugin | eclipse-test-plugin) ;;
    pom)
      if grep -q '<module>' "$module/pom.xml"; then
        echo "Cannot classify module $module (it lists modules of its own)"
        unknown=$((unknown + 1))
      fi
      continue
      ;;
    eclipse-feature | eclipse-repository | eclipse-target-definition) continue ;;
    *)
      echo "Cannot classify module $module (packaging '$packaging')"
      unknown=$((unknown + 1))
      continue
      ;;
  esac
  expected=$((expected + 1))
  for name in $names; do
    if [ -f "$module/$name" ] && [ -r "$module/$name" ]; then
      reports+=("$module/$name")
    else
      echo "No report $module/$name"
      missing=$((missing + 1))
    fi
  done
done < <(sed -n '/<modules>/,/<\/modules>/p' "$parent/pom.xml" | grep -oE '<module>[^<]*</module>' | sed -E 's|^<module>[[:space:]]*||; s|[[:space:]]*</module>$||')

if [ "$expected" -eq 0 ]; then
  echo "::error::No plug-in modules found. This check is likely broken."
  exit 1
fi
if [ "$seen" -ne "$listed" ] || [ "$unknown" -gt 0 ]; then
  echo "::error::Read $seen of $((listed)) listed modules, and $unknown have no pom.xml, an unknown packaging or modules of their own. This check is likely broken."
  exit 1
fi

# Records end at '>', so each one holds the text before a tag and then the tag.
program='
function attr(tag, name,   s, key, quote, rest, end) {
  s = tag
  while (match(s, /[ \t\r\n][^ \t\r\n=]+[ \t\r\n]*=[ \t\r\n]*["\047]/)) {
    key = substr(s, RSTART + 1, RLENGTH - 2)
    sub(/[ \t\r\n]*=[ \t\r\n]*$/, "", key)
    quote = substr(s, RSTART + RLENGTH - 1, 1)
    rest = substr(s, RSTART + RLENGTH)
    end = index(rest, quote)
    if (end == 0) break
    if (key == name) return substr(rest, 1, end - 1)
    s = substr(rest, end + 1)
  }
  return ""
}
function balanced(tag,   s, quote, end) {
  s = tag
  while (match(s, /["\047]/)) {
    quote = substr(s, RSTART, 1)
    s = substr(s, RSTART + 1)
    end = index(s, quote)
    if (end == 0) return 0
    s = substr(s, end + 1)
  }
  return 1
}
function decode(s) {
  gsub(/&lt;/, "<", s); gsub(/&gt;/, ">", s); gsub(/&quot;/, "\"", s); gsub(/&apos;/, "\047", s)
  gsub(/&#10;|&#xa;|&#xA;/, "\n", s); gsub(/&#13;|&#xd;|&#xD;/, "\r", s); gsub(/&amp;/, "\\&", s)
  gsub(/^[ \t\r\n]+|[ \t\r\n]+$/, "", s)
  return s
}
function escape(s, property) {
  gsub(/%/, "%25", s); gsub(/\r/, "%0D", s); gsub(/\n/, "%0A", s)
  if (property) { gsub(/:/, "%3A", s); gsub(/,/, "%2C", s) }
  return s
}
function relative(path) {
  path = decode(path)
  return index(path, root) == 1 ? substr(path, length(root) + 1) : path
}
function annotate(path, line, message) {
  printf "::error file=%s,line=%s::%s\n", escape(relative(path), 1), escape(line, 1), escape(message, 0)
}
BEGIN {
  RS = ">"
  label = (mode == "spotbugs" ? "SpotBugs" : (mode == "pmd" ? "PMD and CPD" : "Checkstyle"))
}
FILENAME != current {
  current = FILENAME
  kind = (mode == "pmd" && current ~ /cpd\.xml$/ ? "cpd" : mode)
  top = (kind == "spotbugs" ? "BugCollection" : (kind == "cpd" ? "pmd-cpd" : kind))
  opened = cdata = comment = joining = collecting = duplicated = summarised = 0
  file = ""
}
{
  if (cdata) { if ($0 ~ /\]\]$/) cdata = 0; next }
  if (comment) { if ($0 ~ /--$/) comment = 0; next }
  if (joining) {
    tag = tag ">" $0
  } else {
    start = index($0, "<")
    if (start == 0) { if (collecting) message = message $0 ">"; next }
    if (collecting) message = message substr($0, 1, start - 1)
    tag = substr($0, start + 1)
    if (substr(tag, 1, 8) == "![CDATA[") { if (tag !~ /\]\]$/) cdata = 1; next }
    if (substr(tag, 1, 3) == "!--") { if (length(tag) < 5 || tag !~ /--$/) comment = 1; next }
    if (tag ~ /^[!?]/) next
  }
  joining = !balanced(tag)
  if (joining) next

  closing = (substr(tag, 1, 1) == "/")
  name = (closing ? substr(tag, 2) : tag)
  if (match(name, /[ \t\r\n\/]/)) name = substr(name, 1, RSTART - 1)

  if (name == top) {
    if (!closing) opened = 1
    if (opened && (closing || substr(tag, length(tag)) == "/")) complete[current] = 1
  } else if (kind == "spotbugs") {
    if (closing) next
    if (name == "Errors" && !summarised) {
      summarised = 1
      errors[current] = attr(tag, "errors")
      classes[current] = attr(tag, "missingClasses")
    } else if (name == "Error") {
      entries[current]++
    }
  } else if (kind == "pmd") {
    if (name == "file" && !closing) {
      file = attr(tag, "name")
    } else if (name == "violation" && !closing) {
      collecting = 1
      message = ""
      line = attr(tag, "beginline")
      rule = attr(tag, "rule")
    } else if (name == "violation") {
      collecting = 0
      violations++
      annotate(file, line, decode(rule) ": " decode(message))
    } else if (name == "error" && !closing) {
      failures++
      annotate(attr(tag, "filename"), 1, "PMD processing error: " decode(attr(tag, "msg")))
    }
  } else if (kind == "cpd") {
    if (name == "duplication" && !closing) {
      duplicated = 1
      locations = 0
      lines = attr(tag, "lines")
    } else if (name == "file" && duplicated) {
      locations++
      paths[locations] = attr(tag, "path")
      starts[locations] = attr(tag, "line")
    } else if (name == "duplication") {
      duplicated = 0
      duplications++
      message = "CPD: " lines " duplicated lines, also at"
      for (i = 2; i <= locations; i++) message = message (i > 2 ? "," : "") " " relative(paths[i]) ":" starts[i]
      annotate(paths[1], starts[1], message)
    }
  } else if (kind == "checkstyle") {
    if (name == "file" && !closing) {
      file = attr(tag, "name")
    } else if (name == "error" && !closing) {
      severity = attr(tag, "severity")
      if (severity == "error" || severity == "warning") {
        violations++
        rule = attr(tag, "source")
        sub(/.*\./, "", rule)
        sub(/Check$/, "", rule)
        annotate(file, attr(tag, "line"), rule ": " decode(attr(tag, "message")))
      }
    }
  }
}
END {
  for (i = 1; i < ARGC; i++) {
    current = ARGV[i]
    if (!complete[current] || (mode == "spotbugs" && (errors[current] !~ /^[0-9]+$/ || classes[current] !~ /^[0-9]+$/))) {
      print "Unreadable " label " report " current
      unreadable++
    } else if (mode == "spotbugs") {
      if (errors[current] + entries[current] > 0) {
        printf "SpotBugs analysis errors in %s (errors=%d, Error elements: %d)\n", current, errors[current], entries[current]
        failures++
      }
      missing_classes += classes[current]
    }
  }
  if (mode == "spotbugs") found = sprintf("%d reports with analysis errors", failures)
  else if (mode == "checkstyle") found = sprintf("%d Checkstyle violations", violations)
  else found = sprintf("%d PMD violations, %d PMD processing errors, %d CPD duplications", violations, failures, duplications)
  if (missing + unreadable + failures + violations + duplications > 0) {
    printf "::error::%s; %d reports missing and %d unreadable in %d plug-in modules.\n", found, missing, unreadable, expected
    exit 1
  }
  printf "All %d plug-in modules have %s reports: %s", expected, label, found
  if (mode == "spotbugs") printf ", %d missing classes", missing_classes
  print "."
}
'
awk -v mode="$mode" -v root="$PWD/" -v expected="$expected" -v missing="$missing" "$program" ${reports[@]+"${reports[@]}"} </dev/null
