package padeladapter;

import java.util.ArrayList;
import libpadeldescriptor.PaDELStandardize;
import org.openscience.cdk1.DefaultChemObjectBuilder;
import org.openscience.cdk1.exception.InvalidSmilesException;
import org.openscience.cdk1.interfaces.IMolecule;
import org.openscience.cdk1.qsar.DescriptorValue;
import org.openscience.cdk1.qsar.IMolecularDescriptor;
import org.openscience.cdk1.qsar.result.DoubleArrayResult;
import org.openscience.cdk1.qsar.result.DoubleArrayResultType;
import org.openscience.cdk1.qsar.result.DoubleResult;
import org.openscience.cdk1.qsar.result.DoubleResultType;
import org.openscience.cdk1.qsar.result.IDescriptorResult;
import org.openscience.cdk1.qsar.result.IntegerArrayResult;
import org.openscience.cdk1.smiles.SmilesParser;

/**
 *
 * @author Alberto Manganaro (a.manganaro@kode-solutions.net)
 */
public class PadelInterface {

    private final SmilesParser SP;
    private final PaDELStandardize PS;
    private IMolecule CurMol;
    
    
    public PadelInterface() {
        
        CurMol = null;
        
        // Init SMILES parser
        // CHECK: flags and options to be set for the parser??
        SP = new SmilesParser(DefaultChemObjectBuilder.getInstance());
        SP.setPreservingAromaticity(true);    
        
        // Init Standardizer
        // CHECK: flags and options to be set for the standardizer??
        PS = new PaDELStandardize();
        PS.setRemoveSalt(false);
        PS.setDearomatize(true);
        PS.setStandardizeTautomers(false);
        PS.setStandardizeNitro(true);
        PS.setRetain3D(false);        
    }
    
    
    public void SetSMILES(String SMILES) throws Exception {
        
        // Parse SMILES
        IMolecule StuctFromSMI;
        try {
            StuctFromSMI = SP.parseSmiles(SMILES);
        } catch (InvalidSmilesException ex) {
            throw new Exception("Unable to parse SMILES - " + ex.getMessage());
        }
        
        // Standardize structure
        try {
            CurMol = (IMolecule)PS.Standardize(StuctFromSMI);
        } catch (Exception ex) {
            throw new Exception("Unable to standardize molecule - " + ex.getMessage());
        }
    }
    
    
    public double[] CalculateDescriptors(IMolecularDescriptor DescBlock, 
            ArrayList<String> DescNames) throws Exception {
        
        if (CurMol == null)
            throw new Exception("No molecule set");
        
        DescriptorValue dv = DescBlock.calculate(CurMol);
        
        IDescriptorResult RT = DescBlock.getDescriptorResultType();
        DoubleArrayResult descD = null;
        DoubleResult descDsingle = null;
        IntegerArrayResult descI = null;
        if (RT.getClass() == DoubleArrayResultType.class)
            descD = (DoubleArrayResult)dv.getValue();
        else if ( (RT.getClass() == DoubleResultType.class) || (RT.getClass() == DoubleResult.class) ) 
            descDsingle = (DoubleResult)dv.getValue();
        else if (RT.getClass() == IntegerArrayResult.class)
            descI = (IntegerArrayResult)dv.getValue();
        
        double[] Results = new double[DescNames.size()];
        int n = DescBlock.getDescriptorNames().length;

        for (int idx=0; idx<DescNames.size(); idx++) {
            boolean found = false;
            for (int i=0; i<n; i++)
                if (DescBlock.getDescriptorNames()[i].equals(DescNames.get(idx))) {
                    if (RT.getClass() == DoubleArrayResultType.class)
                        Results[idx] = descD.get(i);
                    if ( (RT.getClass() == DoubleResultType.class)  || (RT.getClass() == DoubleResult.class) )
                        Results[idx] = descDsingle.doubleValue();
                    if (RT.getClass() == IntegerArrayResult.class)
                        Results[idx] = descI.get(i);
                    found = true;
                }
            if (!found)
                throw new Exception("Descriptor not found: " + DescNames.get(idx));
            
        }

        return Results;
    }
    
    
}
