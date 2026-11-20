package insilico.padel.request;

import java.util.ArrayList;

/**
 * One block of descriptors to calculate, exchanged as JSON.
 * <p>
 * {@code DescriptorsBlock} is the simple class name of the PaDEL descriptor block (e.g.
 * {@code AutocorrelationDescriptor}, {@code ALOGPDescriptor}); {@code DescriptorNames} are the names of the single
 * descriptors wanted from that block, returned in the same order.
 */
public class padelBlockRequest {
    public String DescriptorsBlock;
    public ArrayList<String> DescriptorNames = new ArrayList<>();

}
