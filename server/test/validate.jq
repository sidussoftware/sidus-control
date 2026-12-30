# Checks the input against the part of JSON Schema that status.schema.json uses (the test images have no validator).
# A keyword that is not handled here is an error, so that nothing in the schema is silently ignored.
# Usage: jq -e --slurpfile schema status.schema.json -f validate.jq

def valid($s):
  . as $v
  | (($s | keys) - ["$schema", "title", "type", "enum", "const", "minimum", "required", "additionalProperties",
      "properties", "items", "if", "then", "else"]) as $unknown
  | if $unknown != [] then error("unknown keywords: \($unknown)") else . end
  | (($s | has("type") | not) or
      ([$s.type] | flatten | any(. == ($v | type) or (. == "integer" and ($v | type) == "number" and $v == ($v | floor)))))
    and (($s | has("enum") | not) or any($s.enum[]; . == $v))
    and (($s | has("const") | not) or $v == $s.const)
    and (($s | has("minimum") | not) or ($v | type) != "number" or $v >= $s.minimum)
    and (($v | type) != "object" or (
      all($s.required // [] | .[]; . as $key | $v | has($key))
      and ($s.additionalProperties != false or (($v | keys) - ($s.properties | keys)) == [])
      and all($s.properties // {} | to_entries[]; .key as $key | .value as $sub
        | ($v | has($key) | not) or ($v[$key] | valid($sub)))))
    and (($v | type) != "array" or ($s | has("items") | not) or all($v[]; valid($s.items)))
    and (($s | has("if") | not) or (if valid($s.if) then valid($s.then // {}) else valid($s.else // {}) end));

valid($schema[0])
