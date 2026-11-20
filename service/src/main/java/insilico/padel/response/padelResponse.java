package insilico.padel.response;

import java.util.ArrayList;

public class padelResponse {
    public String SMILES = "";
    public boolean Error = false;
    public String ErrorMessage = "";
    public ArrayList<padelDescriptorResponse> Descriptors = new ArrayList<>();
}
