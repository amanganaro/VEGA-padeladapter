package padeladapter;

import padeladapter.dto.PadelBlockRequest;
import padeladapter.dto.PadelDescriptorResponse;
import padeladapter.dto.PadelRequest;
import padeladapter.dto.PadelResponse;
import padeladapter.service.PadelServiceManager;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Calculates PaDEL descriptors through the PaDEL service.
 * <p>
 * PaDEL and the old CDK it carries run in a separate process (PadelService), started on demand and shared by the
 * whole JVM; nothing of them is on the caller's classpath. All the blocks needed for a molecule are sent in a single
 * request, so the molecule is parsed and standardized only once:
 * <pre>
 * double[][] values = new PadelInterface().newRequest(smiles)
 *         .add("AutocorrelationDescriptor", List.of("ATSC4p", "GATS1i"))
 *         .add("EStateAtomTypeDescriptor", List.of("maxHother"))
 *         .calculate();
 * </pre>
 * Blocks are named with the simple class name of the PaDEL descriptor (in {@code libpadeldescriptor} or in
 * {@code org.openscience.cdk1.qsar.descriptors.molecular}). Parsing, standardization and the values are the same as
 * in the previous in-process adapter (0.3).
 *
 * @author Alberto Manganaro (a.manganaro@kode-solutions.net)
 */
public class PadelInterface {

    /** Starts a request for one molecule. */
    public Request newRequest(String smiles) {
        return new Request(smiles);
    }

    /** Descriptor blocks requested for one molecule. */
    public static final class Request {

        private final PadelRequest request = new PadelRequest();

        private Request(String smiles) {
            request.SMILES = smiles;
        }

        /**
         * Adds a block.
         *
         * @param block simple class name of the descriptor block, e.g. {@code AutocorrelationDescriptor}
         * @param descriptorNames descriptors wanted from the block; the values are returned in this order
         * @return this request
         */
        public Request add(String block, Collection<String> descriptorNames) {
            PadelBlockRequest b = new PadelBlockRequest();
            b.DescriptorsBlock = block;
            b.DescriptorNames = new ArrayList<>(descriptorNames);
            request.DescriptorBlocks.add(b);
            return this;
        }

        /**
         * Calculates all the blocks.
         *
         * @return one array per block, in the order the blocks were added, each with the values in the order of the
         * requested names (NaN where PaDEL returns NaN)
         * @throws Exception if the molecule cannot be processed (unparsable SMILES, failed standardization, unknown
         * block or descriptor) or the service is not available
         */
        public double[][] calculate() throws Exception {
            PadelResponse res = PadelServiceManager.getInstance().calculate(request);
            if (res.Error)
                throw new Exception(res.ErrorMessage);

            List<PadelDescriptorResponse> values = res.Descriptors;
            double[][] out = new double[request.DescriptorBlocks.size()][];
            int k = 0;
            for (int b = 0; b < out.length; b++) {
                List<String> names = request.DescriptorBlocks.get(b).DescriptorNames;
                out[b] = new double[names.size()];
                for (int i = 0; i < names.size(); i++, k++) {
                    if (k >= values.size() || !names.get(i).equals(values.get(k).DescriptorName))
                        throw new Exception("Unexpected answer from the PaDEL service: descriptor " + names.get(i)
                                + " missing or out of order");
                    out[b][i] = values.get(k).DescriptorValue;
                }
            }
            if (k != values.size())
                throw new Exception("Unexpected answer from the PaDEL service: " + values.size()
                        + " values for " + k + " descriptors requested");
            return out;
        }
    }
}
