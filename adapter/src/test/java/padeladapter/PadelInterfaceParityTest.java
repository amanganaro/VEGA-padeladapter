package padeladapter;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import padeladapter.service.PadelServiceManager;

import java.io.File;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end check through the real service: the new adapter must return exactly the values of the old in-process
 * adapter (PadelAdapter 0.3, loaded with PadelFullLib in an isolated class loader, since its class has the same
 * name), and fail on the same molecules.
 */
class PadelInterfaceParityTest {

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

    @TempDir
    static Path folder;

    static URLClassLoader reference;

    @BeforeAll
    static void setUp() throws Exception {
        // Service files go to a temporary folder, never to the real user folder
        System.setProperty("vega.padel.folder", folder.toString());
        System.setProperty("vega.padel.idle.minutes", "2");
        File dir = new File("target/reference-adapter");
        URL[] jars = Arrays.stream(dir.listFiles((d, n) -> n.endsWith(".jar")))
                .map(f -> { try { return f.toURI().toURL(); } catch (Exception e) { throw new RuntimeException(e); } })
                .toArray(URL[]::new);
        assertEquals(2, jars.length, "expected PadelAdapter 0.3 and PadelFullLib in " + dir);
        // Parent = platform loader: the new padeladapter.PadelInterface must not be visible from here
        reference = new URLClassLoader(jars, ClassLoader.getPlatformClassLoader());
    }

    @AfterAll
    static void tearDown() throws Exception {
        PadelServiceManager.getInstance().shutdown();
        reference.close();
    }

    /** Old adapter, one fresh instance per molecule as the models did; returns null if it fails. */
    static double[][] referenceValues(String smiles, List<List<String>> names) {
        try {
            Class<?> piClass = reference.loadClass("padeladapter.PadelInterface");
            Class<?> descClass = reference.loadClass("org.openscience.cdk1.qsar.IMolecularDescriptor");
            Object pi = piClass.getConstructor().newInstance();
            piClass.getMethod("SetSMILES", String.class).invoke(pi, smiles);
            Method calc = piClass.getMethod("CalculateDescriptors", descClass, ArrayList.class);
            double[][] out = new double[BLOCKS.size()][];
            for (int b = 0; b < BLOCKS.size(); b++)
                out[b] = (double[]) calc.invoke(pi, newBlock(BLOCKS.get(b)), new ArrayList<>(names.get(b)));
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    static Object newBlock(String name) throws Exception {
        for (String pkg : List.of("libpadeldescriptor", "org.openscience.cdk1.qsar.descriptors.molecular")) {
            try {
                return reference.loadClass(pkg + "." + name).getConstructor().newInstance();
            } catch (ClassNotFoundException ignored) {
                // try the next package
            }
        }
        throw new ClassNotFoundException(name);
    }

    static List<List<String>> allNames() throws Exception {
        List<List<String>> names = new ArrayList<>();
        for (String b : BLOCKS)
            names.add(Arrays.asList((String[]) newBlock(b).getClass().getMethod("getDescriptorNames").invoke(newBlock(b))));
        return names;
    }

    @Test
    void sameValuesAsTheOldAdapter() throws Exception {
        List<List<String>> names = allNames();
        PadelInterface pi = new PadelInterface();
        int compared = 0;
        for (String smiles : SMILES) {
            double[][] expected = referenceValues(smiles, names);
            PadelInterface.Request req = pi.newRequest(smiles);
            for (int b = 0; b < BLOCKS.size(); b++)
                req.add(BLOCKS.get(b), names.get(b));
            if (expected == null) {
                assertThrows(Exception.class, req::calculate, smiles + ": the old adapter failed, the new one did not");
                continue;
            }
            double[][] actual = req.calculate();
            for (int b = 0; b < BLOCKS.size(); b++)
                for (int i = 0; i < names.get(b).size(); i++, compared++)
                    assertEquals(Double.doubleToLongBits(expected[b][i]), Double.doubleToLongBits(actual[b][i]),
                            smiles + " / " + BLOCKS.get(b) + " / " + names.get(b).get(i) + ": expected "
                                    + expected[b][i] + ", got " + actual[b][i]);
        }
        assertTrue(compared > 0);
        System.out.println("Parity through the service: " + compared + " descriptor values identical");
    }

    @Test
    void restartsAServiceThatDied() throws Exception {
        PadelInterface pi = new PadelInterface();
        double[][] first = pi.newRequest("c1ccccc1O").add("TPSADescriptor", List.of("TopoPSA")).calculate();
        Process p = PadelServiceManager.getInstance().getProcess();
        assertNotNull(p);
        int oldPort = PadelServiceManager.getInstance().getPort();
        p.destroyForcibly().waitFor();
        assertFalse(p.isAlive());

        double[][] second = pi.newRequest("c1ccccc1O").add("TPSADescriptor", List.of("TopoPSA")).calculate();
        assertEquals(first[0][0], second[0][0]);
        assertNotNull(PadelServiceManager.getInstance().getProcess());
        assertNotEquals(p, PadelServiceManager.getInstance().getProcess());
        System.out.println("Service restarted: port " + oldPort + " -> " + PadelServiceManager.getInstance().getPort());
    }

    @Test
    void errorsBecomeExceptions() {
        PadelInterface pi = new PadelInterface();
        Exception e = assertThrows(Exception.class,
                () -> pi.newRequest("CCO").add("NoSuchDescriptor", List.of("X")).calculate());
        assertTrue(e.getMessage().contains("NoSuchDescriptor"), e.getMessage());
        assertThrows(Exception.class,
                () -> pi.newRequest("not a smiles").add("TPSADescriptor", List.of("TopoPSA")).calculate());
    }
}
