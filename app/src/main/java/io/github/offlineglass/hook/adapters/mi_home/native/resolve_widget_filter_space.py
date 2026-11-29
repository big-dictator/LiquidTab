"""Verify the actual native filter-space matrix producer and coverage consumer."""
from pathlib import Path
import lzma,struct,sys
from resolve_contract import Elf,unique,ContractError
def resolve(data,symbols=None):
 e=Elf(data)
 if symbols is None:symbols=Elf(lzma.decompress(e.section_bytes(e.sections['.gnu_debugdata']))).symbols()
 def w(a):return struct.unpack_from('<I',data,e.file_offset(a,4))[0]
 # Itanium names encode the full stable native semantic signatures above.
 producer=unique(symbols,'_ZN8impeller25FilterContentsFilterInput18SetEffectTransformERKNS_6MatrixE')
 consumer=unique(symbols,'_ZNK8impeller14FilterContents11GetCoverageERKNS_6EntityE')
 p=producer[1];c=consumer[1]
 # Producer copies all four matrix columns into its owned FilterContents.
 expected={p+8:0xf9400408,p+12:0xad410021,p+16:0xad400c22,p+20:0xa942d514,p+24:0xad030101,p+28:0xad020d02,
           c+0x94:0x91010283,c+0x10c:0xd63f0120}
 if any(w(a)!=v for a,v in expected.items()):raise ContractError('filter-space producer / coverage consumer changed')
 return [(a,data[e.file_offset(a,4):e.file_offset(a,4)+4])for a in sorted(expected)]
def header(checks):
 return '#pragma once\nstatic constexpr unsigned kWidgetFilterEffect=0x40;\nstruct WidgetFilterSpaceCheck{uintptr_t pc;unsigned char bytes[4];};\nstatic constexpr WidgetFilterSpaceCheck kWidgetFilterSpaceChecks[]={\n'+''.join('{'+hex(a)+',{'+','.join(map(str,b))+'}},\n'for a,b in checks)+'};\n'
if __name__=='__main__':Path(sys.argv[2]).write_text(header(resolve(Path(sys.argv[1]).read_bytes())))
