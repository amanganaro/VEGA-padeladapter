package padeladapter.dto;

import java.util.ArrayList;

/**
 * One block of descriptors to calculate (JSON exchange class).
 * <p>
 * Copy of {@code insilico.padel.request.padelBlockRequest} in the service module: Gson matches the two by field
 * name, so the fields must stay identical.
 */
public class PadelBlockRequest {
    /** Simple class name of the PaDEL block, e.g. {@code AutocorrelationDescriptor}. */
    public String DescriptorsBlock;
    public ArrayList<String> DescriptorNames = new ArrayList<>();
}
