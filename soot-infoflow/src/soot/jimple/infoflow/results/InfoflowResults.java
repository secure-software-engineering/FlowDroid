/*******************************************************************************
 * Copyright (c) 2012 Secure Software Engineering Group at EC SPRIDE.
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the GNU Lesser Public License v2.1
 * which accompanies this distribution, and is available at
 * http://www.gnu.org/licenses/old-licenses/gpl-2.0.html
 *
 * Contributors: Christian Fritz, Steven Arzt, Siegfried Rasthofer, Eric
 * Bodden, and others.
 ******************************************************************************/
package soot.jimple.infoflow.results;

import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.apache.commons.lang3.tuple.Pair;
import soot.jimple.InvokeExpr;
import soot.jimple.Stmt;
import soot.jimple.infoflow.InfoflowManager;
import soot.jimple.infoflow.data.Abstraction;
import soot.jimple.infoflow.data.AccessPath;
import soot.jimple.infoflow.river.SecondarySinkDefinition;
import soot.jimple.infoflow.sourcesSinks.definitions.ISourceSinkDefinition;
import soot.util.ConcurrentHashMultiMap;
import soot.util.MultiMap;

/**
 * Class for collecting information flow results
 *
 * @author Steven Arzt
 */
public class InfoflowResults {

	public final static int TERMINATION_SUCCESS = 0;
	public final static int TERMINATION_DATA_FLOW_TIMEOUT = 1;
	public final static int TERMINATION_DATA_FLOW_OOM = 2;
	public final static int TERMINATION_PATH_RECONSTRUCTION_TIMEOUT = 4;
	public final static int TERMINATION_PATH_RECONSTRUCTION_OOM = 8;

	private static final Logger logger = LoggerFactory.getLogger(InfoflowResults.class);

	protected volatile MultiMap<ResultSinkInfo, ResultSourceInfo> results = null;
	protected volatile MultiMap<ResultSinkInfo, ResultSourceInfo> additionalResults = null;
	protected volatile InfoflowPerformanceData performanceData = null;
	protected volatile List<String> exceptions = null;
	protected int terminationState = TERMINATION_SUCCESS;

	protected volatile boolean pathAgnosticResults = true;

	public InfoflowResults() {
	}

	public InfoflowResults(boolean pathAgnosticResults) {
		this.pathAgnosticResults = pathAgnosticResults;
	}

	/**
	 * Gets the exceptions that have happened during the data flow analysis. This
	 * collection is immutable.
	 *
	 * @return exceptions that occurred during the data flow analysis
	 */
	public List<String> getExceptions() {
		return exceptions;
	}

	/**
	 * Adds an exception that has occurred during the data flow analysis to this
	 * result object
	 *
	 * @param ex The exception to add
	 */
	public void addException(String ex) {
		if (exceptions == null) {
			synchronized (this) {
				if (exceptions == null)
					exceptions = new ArrayList<String>();
			}
		}
		exceptions.add(ex);
	}

	/**
	 * Gets the number of entries in this result object
	 *
	 * @return The number of entries in this result object
	 */
	public int size() {
		return this.results == null ? 0 : this.results.size();
	}

	/**
	 * Gets the total number of source-to-sink connections. If there are two
	 * connections along different paths between the same source and sink, size()
	 * will return 1, but numConnections() will return 2.
	 *
	 * @return The number of source-to-sink connections in this result object
	 */
	public int numConnections() {
		int num = 0;
		if (this.results != null)
			for (ResultSinkInfo sink : this.results.keySet())
				num += this.results.get(sink).size();
		return num;
	}

	/**
	 * Gets the total number of additional data flows that can be used for filtering
	 * context-sensitive sinks. The technique for counting flows is equivalent to
	 * numConnections().
	 * 
	 * @return The number of source-to-sink connections in the additional data flows
	 */
	public int numAdditionalFlows() {
		int num = 0;
		if (this.additionalResults != null)
			for (ResultSinkInfo sink : this.additionalResults.keySet())
				num += this.additionalResults.get(sink).size();
		return num;
	}

	/**
	 * Gets whether this result object is empty, i.e. contains no information flows
	 *
	 * @return True if this result object is empty, otherwise false.
	 */
	public boolean isEmpty() {
		return this.results == null || this.results.isEmpty();
	}

	/**
	 * Checks whether this result object contains a sink that exactly matches the
	 * given value.
	 *
	 * @param sink The sink to check for
	 * @return True if this result contains the given value as a sink, otherwise
	 *         false.
	 */
	public boolean containsSink(Stmt sink) {
		for (ResultSinkInfo si : this.results.keySet())
			if (si.getStmt().equals(sink))
				return true;
		return false;
	}

	/**
	 * Checks whether this result object contains a sink with the given method
	 * signature
	 *
	 * @param sinkSignature The method signature to check for
	 * @return True if there is a sink with the given method signature in this
	 *         result object, otherwise false.
	 */
	public boolean containsSinkMethod(String sinkSignature) {
		return !findSinkByMethodSignature(sinkSignature).isEmpty();
	}

	public void addResult(Collection<ISourceSinkDefinition> sinkDefinitions, AccessPath sink, Stmt sinkStmt,
			Collection<ISourceSinkDefinition> sourceDefinitions, AccessPath source, Stmt sourceStmt) {
		for (ISourceSinkDefinition sourceDefinition : sourceDefinitions) {
			for (ISourceSinkDefinition sinkDefinition : sinkDefinitions) {
				this.addResult(new ResultSinkInfo(sinkDefinition, sink, sinkStmt),
						new ResultSourceInfo(sourceDefinition, source, sourceStmt, pathAgnosticResults));
			}
		}
	}

	public Collection<Pair<ResultSourceInfo, ResultSinkInfo>> addResult(
			Collection<ISourceSinkDefinition> sinkDefinitions, AccessPath sink, Stmt sinkStmt,
			Collection<ISourceSinkDefinition> sourceDefinitions, AccessPath source, Stmt sourceStmt, Object userData,
			List<Abstraction> propagationPath, InfoflowManager manager) {
		// Get the statements and the access paths from the abstractions
		List<Stmt> stmtPath = null;
		List<AccessPath> apPath = null;
		List<Stmt> csPath = null;
		if (propagationPath != null) {
			stmtPath = new ArrayList<>(propagationPath.size());
			apPath = new ArrayList<>(propagationPath.size());
			csPath = new ArrayList<>(propagationPath.size());
			for (Abstraction pathAbs : propagationPath) {
				if (pathAbs.getCurrentStmt() != null) {
					stmtPath.add(pathAbs.getCurrentStmt());
					apPath.add(pathAbs.getAccessPath());
					if (csPath != null)
						csPath.add(pathAbs.getCorrespondingCallSite());
				}
			}
		}

		// Add the result
		return addResult(sinkDefinitions, sink, sinkStmt, sourceDefinitions, source, sourceStmt, userData, stmtPath,
				apPath, csPath, manager);
	}

	/**
	 * Adds the given result to this data structure
	 *
	 * @param sinkDefinitions       The definition of the sink
	 * @param sink                  The access path that arrived at the sink
	 *                              statement
	 * @param sinkStmt              The sink statement
	 * @param sourceDefinitions     The definition of the source
	 * @param source                The access path that originated from the source
	 *                              statement
	 * @param sourceStmt            The source statement
	 * @param userData              Optional user data to associate with the source
	 * @param propagationPath       The statements over which the data flow was
	 *                              propagated
	 * @param propagationAccessPath The access paths along the data flow propagation
	 *                              path
	 * @return The new data flow result
	 */
	public Collection<Pair<ResultSourceInfo, ResultSinkInfo>> addResult(
			Collection<ISourceSinkDefinition> sinkDefinitions, AccessPath sink, Stmt sinkStmt,
			Collection<ISourceSinkDefinition> sourceDefinitions, AccessPath source, Stmt sourceStmt, Object userData,
			List<Stmt> propagationPath, List<AccessPath> propagationAccessPath, List<Stmt> propagationCallSites) {
		return addResult(sinkDefinitions, sink, sinkStmt, sourceDefinitions, source, sourceStmt, userData,
				propagationPath, propagationAccessPath, propagationCallSites, null);
	}

	public Collection<Pair<ResultSourceInfo, ResultSinkInfo>> addResult(
			Collection<ISourceSinkDefinition> sinkDefinitions, AccessPath sink, Stmt sinkStmt,
			Collection<ISourceSinkDefinition> sourceDefinitions, AccessPath source, Stmt sourceStmt, Object userData,
			List<Stmt> propagationPath, List<AccessPath> propagationAccessPath, List<Stmt> propagationCallSites,
			InfoflowManager manager) {
		Collection<Pair<ResultSourceInfo, ResultSinkInfo>> results = new HashSet<>(
				sinkDefinitions.size() * sourceDefinitions.size());
		for (ISourceSinkDefinition sourceDefinition : sourceDefinitions) {
			for (ISourceSinkDefinition sinkDefinition : sinkDefinitions) {
				ResultSourceInfo sourceObj = new ResultSourceInfo(sourceDefinition, source, sourceStmt, userData,
						propagationPath, propagationAccessPath, propagationCallSites, pathAgnosticResults);
				ResultSinkInfo sinkObj = new ResultSinkInfo(sinkDefinition, sink, sinkStmt);
				this.addResult(sinkObj, sourceObj);
				results.add(Pair.of(sourceObj, sinkObj));
			}
		}
		return results;
	}

	/**
	 * Adds the given data flow result to this data structure
	 *
	 * @param res The data flow result to add
	 */
	public void addResult(DataFlowResult res) {
		if (res != null) {
			addResult(res.getSink(), res.getSource());
		}
	}

	/**
	 * Adds the given result to this data structure
	 *
	 * @param sink   The sink at which the taint arrived
	 * @param source The source from which the taint originated
	 */
	public void addResult(ResultSinkInfo sink, ResultSourceInfo source) {
		boolean put;
		if (sink.getDefinition() instanceof SecondarySinkDefinition) {
			if (additionalResults == null) {
				synchronized (this) {
					if (additionalResults == null)
						additionalResults = new ConcurrentHashMultiMap<>();
				}
			}
			put = !this.additionalResults.put(sink, source);
		} else {
			if (results == null) {
				synchronized (this) {
					if (results == null)
						results = new ConcurrentHashMultiMap<>();
				}
			}
			put = this.results.put(sink, source);
		}
		if (!put)
			logger.debug("Found two equal paths");
	}

	/**
	 * Adds all results from the given data structure to this one
	 *
	 * @param results The data structure from which to copy the results
	 */
	public void addAll(InfoflowResults results) {
		// We must also accept empty result objects, because even though they do not
		// contain any data flows, they may still contain performance data.
		if (results == null)
			return;

		if (results.getExceptions() != null) {
			for (String e : results.getExceptions())
				addException(e);
		}

		if (!results.isEmpty() && !results.getResults().isEmpty()) {
			for (ResultSinkInfo sink : results.getResults().keySet())
				for (ResultSourceInfo source : results.getResults().get(sink))
					addResult(sink, source);
		}

		if (!results.getAdditionalResults().isEmpty()) {
			for (ResultSinkInfo sink : results.getAdditionalResults().keySet())
				for (ResultSourceInfo source : results.getAdditionalResults().get(sink))
					addResult(sink, source);
		}

		// Sum up the performance data
		if (results.performanceData != null) {
			if (this.performanceData == null)
				this.performanceData = results.performanceData;
			else
				this.performanceData.add(results.performanceData);
		}

		// We aggregate all individual states rather than just taking the best one
		this.terminationState |= results.terminationState;
	}

	/**
	 * Adds the given data flow results to this result object
	 *
	 * @param results The data flow results to add
	 */
	public void addAll(Set<DataFlowResult> results) {
		if (results == null || results.isEmpty())
			return;

		for (DataFlowResult res : results)
			addResult(res);
	}

	/**
	 * Gets all results in this object as a hash map from sinks to sets of sources.
	 *
	 * @return All results in this object as a hash map.
	 */
	public MultiMap<ResultSinkInfo, ResultSourceInfo> getResults() {
		return this.results;
	}

	public MultiMap<ResultSinkInfo, ResultSourceInfo> getAdditionalResults() {
		return this.additionalResults == null ? new ConcurrentHashMultiMap<>() : additionalResults;
	}

	/**
	 * Gets the data flow results in a flat set
	 *
	 * @return The data flow results in a flat set. If no data flows are available,
	 *         the return value is null.
	 */
	public Set<DataFlowResult> getResultSet() {
		if (results == null || results.isEmpty())
			return Collections.emptySet();

		Set<DataFlowResult> set = new HashSet<>(results.size() * 10);
		for (ResultSinkInfo sink : results.keySet()) {
			for (ResultSourceInfo source : results.get(sink))
				set.add(new DataFlowResult(source, sink));
		}
		return set;
	}

	/**
	 * Gets the additional data flow results in a flat set
	 *
	 * @return The additional data flow results in a flat set. If no data flows are
	 *         available, the return value is null.
	 */
	public Set<DataFlowResult> getAdditionalResultSet() {
		if (additionalResults == null || additionalResults.isEmpty())
			return null;

		Set<DataFlowResult> set = new HashSet<>(additionalResults.size() * 10);
		for (ResultSinkInfo sink : additionalResults.keySet()) {
			for (ResultSourceInfo source : additionalResults.get(sink))
				set.add(new DataFlowResult(source, sink));
		}
		return set;
	}

	/**
	 * Checks whether there is a path between the given source and sink.
	 *
	 * @param sink   The sink to which there may be a path
	 * @param source The source from which there may be a path
	 * @return True if there is a path between the given source and sink, false
	 *         otherwise
	 */
	public boolean isPathBetween(Stmt sink, Stmt source) {
		if (this.results == null)
			return false;

		Set<ResultSourceInfo> sources = null;
		for (ResultSinkInfo sI : this.results.keySet()) {
			if (sI.getStmt().equals(sink)) {
				sources = this.results.get(sI);
				break;
			}
		}
		if (sources == null)
			return false;
		for (ResultSourceInfo src : sources)
			if (src.getAccessPath().equals(source))
				return true;
		return false;
	}

	/**
	 * Checks whether there is a path between the given source and sink.
	 *
	 * @param sink   The sink to which there may be a path
	 * @param source The source from which there may be a path
	 * @return True if there is a path between the given source and sink, false
	 *         otherwise
	 */
	public boolean isPathBetween(String sink, String source) {
		if (this.results == null)
			return false;

		for (ResultSinkInfo si : this.results.keySet())
			if (si.getAccessPath().getPlainValue().toString().equals(sink)) {
				Set<ResultSourceInfo> sources = this.results.get(si);
				for (ResultSourceInfo src : sources)
					if (src.getStmt().toString().contains(source))
						return true;
			}
		return false;
	}

	/**
	 * Checks whether there is an information flow between the two given methods
	 * (specified by their respective Soot signatures).
	 *
	 * @param sinkSignature   The sink to which there may be a path
	 * @param sourceSignature The source from which there may be a path
	 * @return True if there is a path between the given source and sink, false
	 *         otherwise
	 */
	public boolean isPathBetweenMethods(String sinkSignature, String sourceSignature) {
		List<ResultSinkInfo> sinkVals = findSinkByMethodSignature(sinkSignature);
		for (ResultSinkInfo si : sinkVals) {
			Set<ResultSourceInfo> sources = this.results.get(si);
			if (sources == null)
				return false;
			for (ResultSourceInfo src : sources)
				if (src.getStmt().containsInvokeExpr()) {
					InvokeExpr expr = src.getStmt().getInvokeExpr();
					if (expr.getMethod().getSignature().equals(sourceSignature))
						return true;
				}
		}
		return false;
	}

	/**
	 * Finds the entry for a sink method with the given signature
	 *
	 * @param sinkSignature The sink's method signature to look for
	 * @return The key of the entry with the given method signature if such an entry
	 *         has been found, otherwise null.
	 */
	private List<ResultSinkInfo> findSinkByMethodSignature(String sinkSignature) {
		if (this.results == null)
			return Collections.emptyList();

		List<ResultSinkInfo> sinkVals = new ArrayList<>();
		for (ResultSinkInfo si : this.results.keySet())
			if (si.getStmt().containsInvokeExpr()) {
				InvokeExpr expr = si.getStmt().getInvokeExpr();
				if (expr.getMethod().getSignature().equals(sinkSignature))
					sinkVals.add(si);
			}
		return sinkVals;
	}

	/**
	 * Prints all results stored in this object to the standard output
	 */
	public void printResults() {
		if (this.results == null)
			return;

		for (ResultSinkInfo sink : this.results.keySet()) {
			logger.info("Found a flow to sink {}, from the following sources:", sink);
			for (ResultSourceInfo source : this.results.get(sink)) {
				logger.info("\t- {}", source.getStmt());
				if (source.getPath() != null)
					logger.info("\t\ton Path {}", Arrays.toString(source.getPath()));
			}
		}
	}

	/**
	 * Prints all results stored in this object to the given writer
	 *
	 * @param wr The writer to which to print the results
	 * @throws IOException Thrown when data writing fails
	 */
	public void printResults(Writer wr) throws IOException {
		if (this.results == null)
			return;

		for (ResultSinkInfo sink : this.results.keySet()) {
			wr.write("Found a flow to sink " + sink + ", from the following sources:\n");
			for (ResultSourceInfo source : this.results.get(sink)) {
				wr.write("\t- " + source.getStmt() + "\n");
				if (source.getPath() != null)
					wr.write("\t\ton Path " + Arrays.toString(source.getPath()) + "\n");
			}
		}
	}

	/**
	 * Removes all results from the data structure
	 */
	public void clear() {
		this.results = null;
	}

	/**
	 * Gets the termination state that describes whether the data flow analysis
	 * terminated normally or whether one or more phases terminated prematurely due
	 * to a timeout or an out-of-memory condition
	 *
	 * @return The termination state
	 */
	public int getTerminationState() {
		return terminationState;
	}

	/**
	 * Sets the termination state that describes whether the data flow analysis
	 * terminated normally or whether one or more phases terminated prematurely due
	 * to a timeout or an out-of-memory condition
	 *
	 * @param terminationState The termination state
	 */
	public void setTerminationState(int terminationState) {
		this.terminationState = terminationState;
	}

	/**
	 * Gets whether the analysis was aborted due to a timeout
	 *
	 * @return True if the analysis was aborted due to a timeout, otherwise false
	 */
	public boolean wasAbortedTimeout() {
		return ((terminationState & TERMINATION_DATA_FLOW_TIMEOUT) == TERMINATION_DATA_FLOW_TIMEOUT)
				|| ((terminationState
						& TERMINATION_PATH_RECONSTRUCTION_TIMEOUT) == TERMINATION_PATH_RECONSTRUCTION_TIMEOUT);
	}

	/**
	 * Gets whether the analysis was terminated because it ran out of memory
	 *
	 * @return True if the analysis was terminated because it ran out of memory,
	 *         otherwise false
	 */
	public boolean wasTerminatedOutOfMemory() {
		return ((terminationState & TERMINATION_DATA_FLOW_OOM) == TERMINATION_DATA_FLOW_OOM)
				|| ((terminationState & TERMINATION_PATH_RECONSTRUCTION_OOM) == TERMINATION_PATH_RECONSTRUCTION_OOM);
	}

	/**
	 * Gets the performance data on this FlowDroid run
	 *
	 * @return The performance data on this FlowDroid run
	 */
	public InfoflowPerformanceData getPerformanceData() {
		return performanceData;
	}

	/**
	 * Sets the performance data on this FlowDroid run
	 *
	 * @param performanceData The performance data on this FlowDroid run
	 */
	public void setPerformanceData(InfoflowPerformanceData performanceData) {
		this.performanceData = performanceData;
	}

	/**
	 * Adds the given performance data to this result object
	 *
	 * @param performanceData The performance data to add
	 */
	public void addPerformanceData(InfoflowPerformanceData performanceData) {
		// don't duplicate performance data
		if (performanceData == this.performanceData)
			return;

		if (this.performanceData == null)
			this.performanceData = performanceData;
		else
			this.performanceData.add(performanceData);
	}

	/**
	 * Removes the given data flow result from this result set
	 * 
	 * @param result The result to remove
	 */
	public void remove(DataFlowResult result) {
		results.remove(result.getSink(), result.getSource());
	}

	/**
	 * Removes the given data flow result from this result set
	 *
	 * @param sink
	 * @param source
	 */
	public void remove(ResultSourceInfo source, ResultSinkInfo sink) {
		results.remove(sink, source);
	}

	/**
	 * Removes the given data flow result from this result set
	 *
	 * @param sink
	 */
	public void remove(ResultSinkInfo sink) {
		results.remove(sink);
	}

	/**
	 * Removes the given data flow result from this result set
	 *
	 * @param sinks
	 */
	public void removeAll(Collection<ResultSinkInfo> sinks) {
		for (ResultSinkInfo sink : sinks)
			remove(sink);
	}

	/**
	 * Gets all sink statements to which there is at least one data flow
	 * 
	 * @return The set of sink statements to which there is at least one data flow
	 */
	public Set<Stmt> getAllSinkStmts() {
		if (this.results == null)
			return Collections.emptySet();
		return this.results.keySet().stream().map(s -> s.getStmt()).collect(Collectors.toSet());
	}

	/**
	 * Gets all source statements from which there is at least one data flow
	 * 
	 * @return The set of source statements from which there is at least one data
	 *         flow
	 */
	public Set<Stmt> getAllSourceStmts() {
		if (this.results == null)
			return Collections.emptySet();
		return this.results.values().stream().map(s -> s.getStmt()).collect(Collectors.toSet());
	}

	@Override
	public String toString() {
		if (this.results == null)
			return "<no results>";

		boolean isFirst = true;
		StringBuilder sb = new StringBuilder();
		for (ResultSinkInfo sink : this.results.keySet())
			for (ResultSourceInfo source : this.results.get(sink)) {
				if (!isFirst)
					sb.append(", ");
				isFirst = false;

				sb.append(source);
				sb.append(" -> ");
				sb.append(sink);
			}
		return sb.toString();
	}

	@Override
	public int hashCode() {
		final int prime = 31;
		int result = 1;
		result = prime * result + ((exceptions == null) ? 0 : exceptions.hashCode());
		result = prime * result + ((performanceData == null) ? 0 : performanceData.hashCode());
		result = prime * result + ((results == null) ? 0 : results.hashCode());
		result = prime * result + terminationState;
		return result;
	}

	@Override
	public boolean equals(Object obj) {
		if (this == obj)
			return true;
		if (obj == null)
			return false;
		if (getClass() != obj.getClass())
			return false;
		InfoflowResults other = (InfoflowResults) obj;
		if (exceptions == null) {
			if (other.exceptions != null)
				return false;
		} else if (!exceptions.equals(other.exceptions))
			return false;
		if (performanceData == null) {
			if (other.performanceData != null)
				return false;
		} else if (!performanceData.equals(other.performanceData))
			return false;
		if (results == null) {
			if (other.results != null)
				return false;
		} else if (!results.equals(other.results))
			return false;
		if (terminationState != other.terminationState)
			return false;
		return true;
	}

}