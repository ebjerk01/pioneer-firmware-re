// Ghidra headless reproducer for the SPH-DA230DAB uITRON firmware version-compare branch.
//
// Target: uitron_K_code13.bin (13.6 MB code slice of bs_arm_app.bin), imported into a Ghidra
// project with image base 0x200FE600 (so vaddr = file_offset + 0x200FE600). Run against the
// already-analyzed project:
//
//   analyzeHeadless <projdir> <projname> -process uitron_K_code13.bin -noanalysis \
//       -scriptPath <dir> -postScript find_version_compare.java
//
// It decompiles the comparator FUN_202e93bc @ 0x202e93bc (its param_1==2 branch is the
// model+version gate), the signed byte-compare primitive FUN_20299fd0, the mode gate
// FUN_202e93a4/FUN_202e2cc8, and the VUP state machine FUN_202e98a4, and dumps the ARM asm
// of the decisive comparison. See models/sph-da230dab/FINDINGS.md § "(c) EXACT uITRON
// version-compare branch" for the interpretation.
import ghidra.app.script.GhidraScript;
import ghidra.app.decompiler.*;
import ghidra.program.model.address.*;
import ghidra.program.model.listing.*;

public class find_version_compare extends GhidraScript {
  DecompInterface dec;
  public void run() throws Exception {
    dec = new DecompInterface();
    dec.openProgram(currentProgram);
    FunctionManager fm = currentProgram.getFunctionManager();
    long[] targets = {
      0x202e93bcL, // comparator (param_1==2 = model+version gate)
      0x20299fd0L, // FUN_20299fd0(a,b,n): signed byte-compare, +1 if a>b, -1 if a<b, 0 equal
      0x202e93a4L, // gate enable: FUN_202e2cc8() < 3
      0x202e2cc8L, // mode byte DAT_a0191305 (>=3 bypasses the whole gate)
      0x202e98a4L, // VUP state machine / driver
      0x202ea4a8L  // stores current version int from ISC (_DAT_a01b89fc) + display strings
    };
    for (long t : targets) {
      Function f = fm.getFunctionAt(toAddr(t));
      if (f == null) f = fm.getFunctionContaining(toAddr(t));
      println("\n######## " + toAddr(t) + " -> " + (f != null ? f.getName() : "<none>") + " ########");
      if (f != null) {
        DecompileResults r = dec.decompileFunction(f, 150, monitor);
        println(r != null && r.decompileCompleted() ? r.getDecompiledFunction().getC() : "<decompile failed>");
      }
    }
    // ARM asm of the decisive compare (string compare -> cVar5, int compare -> cVar7, gate)
    println("\n==== ASM FUN_202e93bc 0x202e9680..0x202e9710 ====");
    InstructionIterator ii = currentProgram.getListing().getInstructions(toAddr(0x202e9680L), true);
    while (ii.hasNext()) {
      Instruction in = ii.next();
      if (in.getAddress().getOffset() > 0x202e9710L) break;
      println("  " + in.getAddress() + "  " + in);
    }
  }
}
