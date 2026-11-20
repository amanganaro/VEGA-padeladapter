package insilico.padel.engine;

import insilico.padel.request.padelBlockRequest;
import insilico.padel.request.padelRequest;
import insilico.padel.response.padelResponse;
import org.junit.jupiter.api.Test;
import org.openscience.cdk1.qsar.IMolecularDescriptor;
import padeladapter.PadelInterface;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Checks that the service engine returns exactly what the original in-process adapter
 * ({@code padeladapter.PadelInterface}, PadelAdapter 0.3) returns: same values bit for bit (NaN included) for every
 * descriptor of every block used by the VEGA models, and errors on the same molecules.
 */
class PadelCalculatorParityTest {

    /** Every block used today by the core (SludgeDescriptors) and by the PaDEL models. */
    static final List<String> BLOCKS = List.of(
            "AutocorrelationDescriptor", "BaryszMatrixDescriptor", "BurdenModifiedEigenvaluesDescriptor",
            "EStateAtomTypeDescriptor", "ExtendedTopochemicalAtomDescriptor", "HalogenCountDescriptor",
            "MLFERDescriptor", "PaDELHBondAcceptorCountDescriptor", "PaDELHBondDonorCountDescriptor",
            "PaDELWeightedPathDescriptor", "TopologicalChargeDescriptor",
            "ALOGPDescriptor", "BCUTDescriptor", "TPSADescriptor", "VABCDescriptor", "XLogPDescriptor");

    static final List<String> SMILES = List.of(
            "C", "CCO", "c1ccccc1", "c1ccccc1O", "CC(=O)Oc1ccccc1C(=O)O", "c1ccc2ccccc2c1",
            "O=C(O)CCl", "BrC(Br)Br", "ClC=C(Cl)Cl", "FC(F)(F)c1ccc(Cl)cc1", "c1ccncc1", "C1CCNCC1",
            "CC(C)Cc1ccc(cc1)C(C)C(=O)O", "O=[N+]([O-])c1ccccc1", "CC(=O)[O-].[Na+]", "[Na+].[Cl-]",
            "OCC(O)CO", "CS(=O)(=O)N", "O=P(OC)(OC)OC", "C1=CC=CC=C1.",
            "not a smiles", "c1cccc1");

    @Test
    void sameValuesAsTheInProcessAdapter() throws Exception {
        padelCalculator calc = new padelCalculator();
        int compared = 0;
        for (String smiles : SMILES) {
            for (String block : BLOCKS) {
                IMolecularDescriptor reference = DescriptorBlocks.newInstance(block);
                ArrayList<String> names = new ArrayList<>(Arrays.asList(reference.getDescriptorNames()));

                // Reference: the old adapter, a fresh instance per molecule as the models do
                double[] expected = null;
                String expectedError = null;
                try {
                    PadelInterface pi = new PadelInterface();
                    pi.SetSMILES(smiles);
                    expected = pi.CalculateDescriptors(reference, names);
                } catch (Throwable e) {
                    expectedError = e.toString();
                }

                padelRequest req = new padelRequest();
                req.SMILES = smiles;
                padelBlockRequest b = new padelBlockRequest();
                b.DescriptorsBlock = block;
                b.DescriptorNames = names;
                req.DescriptorBlocks.add(b);
                padelResponse res = calc.Calculate(req);

                String where = smiles + " / " + block;
                if (expectedError != null) {
                    assertTrue(res.Error, where + ": adapter failed (" + expectedError + ") but the service did not");
                    continue;
                }
                assertFalse(res.Error, where + ": service failed (" + res.ErrorMessage + ") but the adapter did not");
                assertEquals(names.size(), res.Descriptors.size(), where);
                for (int i = 0; i < names.size(); i++) {
                    assertEquals(names.get(i), res.Descriptors.get(i).DescriptorName, where);
                    // Bit-level comparison: NaN equals NaN, and -0.0 differs from 0.0
                    assertEquals(Double.doubleToLongBits(expected[i]),
                            Double.doubleToLongBits(res.Descriptors.get(i).DescriptorValue),
                            where + " / " + names.get(i) + ": expected " + expected[i] + ", got "
                                    + res.Descriptors.get(i).DescriptorValue);
                    compared++;
                }
            }
        }
        if (compared == 0)
            fail("Nothing compared");
        System.out.println("Parity check: " + compared + " descriptor values identical");
    }

    @Test
    void unknownBlockIsAnErrorNotACrash() {
        padelRequest req = new padelRequest();
        req.SMILES = "CCO";
        padelBlockRequest b = new padelBlockRequest();
        b.DescriptorsBlock = "NoSuchDescriptor";
        b.DescriptorNames.add("X");
        req.DescriptorBlocks.add(b);
        padelResponse res = new padelCalculator().Calculate(req);
        assertTrue(res.Error);
        assertTrue(res.ErrorMessage.contains("NoSuchDescriptor"), res.ErrorMessage);
        assertTrue(res.Descriptors.isEmpty());
    }

    @Test
    void unknownDescriptorNameIsAnError() {
        padelRequest req = new padelRequest();
        req.SMILES = "CCO";
        padelBlockRequest b = new padelBlockRequest();
        b.DescriptorsBlock = "TPSADescriptor";
        b.DescriptorNames.add("NoSuchName");
        req.DescriptorBlocks.add(b);
        padelResponse res = new padelCalculator().Calculate(req);
        assertTrue(res.Error);
        assertTrue(res.Descriptors.isEmpty());
    }
}
