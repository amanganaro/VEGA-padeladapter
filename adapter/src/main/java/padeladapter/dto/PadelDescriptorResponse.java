package padeladapter.dto;

/**
 * One calculated descriptor (JSON exchange class).
 * <p>
 * Copy of {@code insilico.padel.response.padelDescriptorResponse} in the service module: Gson matches the two by
 * field name, so the fields must stay identical.
 */
public class PadelDescriptorResponse {
    public String DescriptorBlock;
    public String DescriptorName;
    public double DescriptorValue;
}
