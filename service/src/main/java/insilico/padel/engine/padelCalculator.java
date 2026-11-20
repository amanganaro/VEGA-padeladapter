package insilico.padel.engine;

import insilico.padel.request.padelBlockRequest;
import insilico.padel.request.padelRequest;
import insilico.padel.response.padelDescriptorResponse;
import insilico.padel.response.padelResponse;
import libpadeldescriptor.PaDELStandardize;
import org.openscience.cdk1.DefaultChemObjectBuilder;
import org.openscience.cdk1.exception.InvalidSmilesException;
import org.openscience.cdk1.interfaces.IMolecule;
import org.openscience.cdk1.qsar.DescriptorValue;
import org.openscience.cdk1.qsar.IMolecularDescriptor;
import org.openscience.cdk1.qsar.result.*;
import org.openscience.cdk1.smiles.SmilesParser;


/**
 * Calculates PaDEL descriptors for one molecule.
 * <p>
 * Parsing, standardization and value extraction are deliberately an exact copy of
 * {@code padeladapter.PadelInterface} (PadelAdapter 0.3), quirks included, so that the service returns the very
 * same values the models got in-process. Not thread-safe: the HTTP layer serves one request at a time.
 */
public class padelCalculator {


    private final SmilesParser SP;
    private final PaDELStandardize PS;


    public padelCalculator() {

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


    public padelResponse Calculate(padelRequest req) {

        padelResponse res = new padelResponse();
        if (req == null || req.SMILES == null || req.SMILES.isBlank())
            return error(res, "No SMILES provided");

        // Response contains the exact SMILES provided as input (no processing on it)
        res.SMILES = req.SMILES;

        // Parse SMILES
        IMolecule StuctFromSMI;
        try {
            StuctFromSMI = SP.parseSmiles(req.SMILES);
        } catch (InvalidSmilesException ex) {
            return error(res, "Unable to parse SMILES - " + ex.getMessage());
        } catch (Throwable ex) {
            return error(res, "Unable to parse SMILES - " + ex);
        }

        // Standardize structure
        IMolecule CurMol;
        try {
            CurMol = (IMolecule)PS.Standardize(StuctFromSMI);
        } catch (Throwable ex) {
            return error(res, "Unable to standardize molecule - " + ex.getMessage());
        }

        if (req.DescriptorBlocks == null)
            return res;

        // Cycle on all descriptors blocks to calculate descriptors
        for (padelBlockRequest curBlock : req.DescriptorBlocks) {

            IMolecularDescriptor DescBlock;
            try {
                DescBlock = DescriptorBlocks.newInstance(curBlock.DescriptorsBlock);
            } catch (IllegalArgumentException ex) {
                return error(res, ex.getMessage());
            } catch (ReflectiveOperationException ex) {
                return error(res, "Unable to create descriptor block " + curBlock.DescriptorsBlock + " - " + ex);
            }

            try {
                calculateBlock(CurMol, DescBlock, curBlock, res);
            } catch (Throwable ex) {
                // A failing block must never bring the service down: report it as a molecule error
                return error(res, "Error calculating block " + curBlock.DescriptorsBlock + " - " + ex);
            }
            if (res.Error)
                return res;
        }

        return res;
    }


    /**
     * Calculates one block and appends the requested descriptors to the response. Same logic as
     * {@code PadelInterface.CalculateDescriptors}.
     */
    private static void calculateBlock(IMolecule CurMol, IMolecularDescriptor DescBlock,
                                       padelBlockRequest curBlock, padelResponse res) {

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

        int n = DescBlock.getDescriptorNames().length;

        if (curBlock.DescriptorNames == null)
            return;

        for (String descName : curBlock.DescriptorNames) {
            boolean found = false;
            double val = Double.NaN;
            for (int i=0; i<n; i++)
                if (DescBlock.getDescriptorNames()[i].equals(descName)) {
                    if (RT.getClass() == DoubleArrayResultType.class)
                        val = descD.get(i);
                    if ( (RT.getClass() == DoubleResultType.class)  || (RT.getClass() == DoubleResult.class) )
                        val = descDsingle.doubleValue();
                    if (RT.getClass() == IntegerArrayResult.class)
                        val = descI.get(i);
                    found = true;
                }
            if (!found) {
                error(res, "Unable to find descriptor:  " + descName);
                return;
            }
            padelDescriptorResponse desc = new padelDescriptorResponse();
            desc.DescriptorBlock = curBlock.DescriptorsBlock;
            desc.DescriptorName = descName;
            desc.DescriptorValue = val;

            res.Descriptors.add(desc);
        }
    }


    private static padelResponse error(padelResponse res, String message) {
        res.Error = true;
        res.ErrorMessage = message;
        // No partial results: a molecule either has all the requested descriptors or none
        res.Descriptors.clear();
        return res;
    }


}
