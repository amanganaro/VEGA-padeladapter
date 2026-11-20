package padeladapter.dto;

import java.util.ArrayList;

/**
 * Request of the service {@code /calculate} endpoint (JSON exchange class): one molecule and its blocks.
 * <p>
 * Copy of {@code insilico.padel.request.padelRequest} in the service module: Gson matches the two by field name,
 * so the fields must stay identical.
 */
public class PadelRequest {
    public String SMILES;
    public ArrayList<PadelBlockRequest> DescriptorBlocks = new ArrayList<>();
}
