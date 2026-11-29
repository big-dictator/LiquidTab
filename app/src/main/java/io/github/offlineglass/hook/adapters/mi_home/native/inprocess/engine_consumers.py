"""Closed migration of native engine consumers, including patch tables."""
import re
NUMBER=r'(?:0x[0-9a-fA-F]+|[0-9]+)'
PATTERNS=[r'(\bengine\s*\+\s*)('+NUMBER+r')\b',r'(\{\s*&engine\s*,\s*)('+NUMBER+r')\b']
def validate_source(source):
 for pattern in PATTERNS:
  m=re.search(pattern,source)
  if m:raise ValueError('unbound literal native engine consumer: '+m[0])
def rewrite_engine_literals(source,mapping):
 for pattern in PATTERNS:
  def replace(m):
   pc=int(m[2],0)
   if pc not in mapping:raise ValueError('engine consumer lacks a verified semantic contract: '+m[0])
   return m[1]+'home_engine_value(%d)'%mapping[pc]
  source=re.sub(pattern,replace,source)
 validate_source(source);return source
