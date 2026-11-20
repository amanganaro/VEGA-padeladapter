package insilico.padel.request;

import java.util.ArrayList;

/**
 * Request of the {@code /calculate} endpoint, exchanged as JSON: one molecule (as SMILES) and the descriptor blocks
 * to calculate on it.
 */
public class padelRequest {
    public String SMILES;
    public ArrayList<padelBlockRequest> DescriptorBlocks = new ArrayList<>();
}
