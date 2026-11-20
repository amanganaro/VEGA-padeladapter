package padeladapter.dto;

import java.util.ArrayList;

/**
 * Answer of the service {@code /calculate} endpoint (JSON exchange class).
 * <p>
 * Copy of {@code insilico.padel.response.padelResponse} in the service module: Gson matches the two by field name,
 * so the fields must stay identical.
 */
public class PadelResponse {
    public String SMILES = "";
    public boolean Error = false;
    public String ErrorMessage = "";
    public ArrayList<PadelDescriptorResponse> Descriptors = new ArrayList<>();
}
