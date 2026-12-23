/*
 * Portions of this file are derived from the Okapi Framework 1.48.0, in particular
 * net.sf.okapi.common.filters.ThreadSafeFilterConfigurationMapper and FilterConfigurationMapper.
 *
 * Copyright (C) 2009-2013 by the Okapi Framework contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Changes for Catnib: the mapper is immutable, returns defensive copies, and rejects every
 * operation that would modify it.
 */
package com.catnib.poc.documentio.okapi;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Spliterator;
import java.util.TreeMap;
import java.util.function.Consumer;
import net.sf.okapi.common.IParameters;
import net.sf.okapi.common.IParametersEditor;
import net.sf.okapi.common.exceptions.OkapiEditorCreationException;
import net.sf.okapi.common.exceptions.OkapiFilterCreationException;
import net.sf.okapi.common.filters.FilterConfiguration;
import net.sf.okapi.common.filters.FilterInfo;
import net.sf.okapi.common.filters.IFilter;
import net.sf.okapi.common.filters.IFilterConfigurationMapper;

@SuppressWarnings("removal")
final class FrozenFilterConfigurationMapper implements IFilterConfigurationMapper {

  private final Map<String, FilterConfiguration> configurationsById;

  FrozenFilterConfigurationMapper(Map<String, FilterConfiguration> sourceConfigurations) {
    TreeMap<String, FilterConfiguration> copiedConfigurations = new TreeMap<>();
    sourceConfigurations.forEach(
        (configId, configuration) ->
            copiedConfigurations.put(configId, copyConfiguration(configuration)));
    this.configurationsById = Collections.unmodifiableMap(copiedConfigurations);
  }

  private RuntimeException unsupported() {
    return new UnsupportedOperationException("Mapper is frozen");
  }

  @Override
  public void addCustomConfiguration(String configId, IParameters parameters) {
    throw unsupported();
  }

  @Override
  public void addCustomConfiguration(String configId, String parameters) {
    throw unsupported();
  }

  @Override
  public void addConfigurations(String filterClass) {
    throw unsupported();
  }

  @Override
  public void addConfiguration(FilterConfiguration config) {
    throw unsupported();
  }

  @Override
  public void clearConfigurations(boolean customOnly) {
    throw unsupported();
  }

  @Override
  public void removeConfiguration(String configId) {
    throw unsupported();
  }

  @Override
  public void removeConfigurations(String filterClass) {
    throw unsupported();
  }

  @Override
  public void saveCustomParameters(FilterConfiguration config, IParameters params) {
    throw unsupported();
  }

  @Override
  public void deleteCustomParameters(FilterConfiguration config) {
    throw unsupported();
  }

  @Override
  public IFilter createFilter(String configId, IFilter existingFilter) {
    FilterConfiguration configuration = configurationsById.get(configId);
    if (configuration == null) {
      return null;
    }

    IFilter filter =
        canReuse(existingFilter, configuration.filterClass)
            ? existingFilter
            : instantiateFilter(configuration.filterClass);
    filter.setFilterConfigurationMapper(this);

    IParameters filterParameters = filter.getParameters();
    if (filterParameters != null) {
      if (configuration.parameters != null) {
        filterParameters.fromString(configuration.parameters.toString());
      } else if (configuration.parametersLocation != null) {
        filterParameters.load(
            filter.getClass().getResourceAsStream(configuration.parametersLocation), false);
      } else {
        filterParameters.reset();
      }
      filter.setParameters(filterParameters);
    }
    return filter;
  }

  @Override
  public IFilter createFilter(String configId) {
    return createFilter(configId, null);
  }

  @Override
  public IParametersEditor createConfigurationEditor(String configId, IFilter existingFilter)
      throws OkapiFilterCreationException, OkapiEditorCreationException {
    throw unsupported();
  }

  @Override
  public IParametersEditor createConfigurationEditor(String configId)
      throws OkapiFilterCreationException, OkapiEditorCreationException {
    throw unsupported();
  }

  @Override
  public FilterConfiguration getConfiguration(String configId) {
    return copyConfiguration(configurationsById.get(configId));
  }

  @Override
  public FilterConfiguration getDefaultConfiguration(String mimeType) {
    FilterConfiguration autoXliff = configurationsById.get("okf_autoxliff");
    if (autoXliff != null && mimeType != null && mimeType.equals(autoXliff.mimeType)) {
      return copyConfiguration(autoXliff);
    }

    FilterConfiguration defaultConfig = null;
    for (FilterConfiguration configuration : configurationsById.values()) {
      if (configuration.mimeType == null || !configuration.mimeType.equals(mimeType)) {
        continue;
      }
      if (configuration.parametersLocation == null) {
        return copyConfiguration(configuration);
      }
      if (defaultConfig == null) {
        defaultConfig = configuration;
      }
    }
    return copyConfiguration(defaultConfig);
  }

  @Override
  public FilterConfiguration getDefaultConfigurationFromExtension(String ext) {
    if (ext == null || ext.isBlank()) {
      return null;
    }

    String normalized = ext.toLowerCase() + ";";
    if (normalized.charAt(0) != '.') {
      normalized = "." + normalized;
    }

    FilterConfiguration autoXliff = configurationsById.get("okf_autoxliff");
    if (autoXliff != null
        && autoXliff.extensions != null
        && autoXliff.extensions.contains(normalized)) {
      return copyConfiguration(autoXliff);
    }

    for (FilterConfiguration configuration : configurationsById.values()) {
      if (configuration.extensions == null) {
        continue;
      }
      String extensions = configuration.extensions + ";";
      if (extensions.contains(normalized)) {
        return copyConfiguration(configuration);
      }
    }
    return null;
  }

  @Override
  public List<FilterInfo> getFiltersInfo() {
    throw unsupported();
  }

  @Override
  public Iterator<FilterConfiguration> getAllConfigurations() {
    return copyConfigurations(configurationsById.values()).iterator();
  }

  @Override
  public List<FilterConfiguration> getMimeConfigurations(String mimeType) {
    List<FilterConfiguration> matches = new ArrayList<>();
    for (FilterConfiguration configuration : configurationsById.values()) {
      if (mimeType != null && mimeType.equals(configuration.mimeType)) {
        matches.add(copyConfiguration(configuration));
      }
    }
    return matches;
  }

  @Override
  public List<FilterConfiguration> getFilterConfigurations(String filterClass) {
    List<FilterConfiguration> matches = new ArrayList<>();
    for (FilterConfiguration configuration : configurationsById.values()) {
      if (filterClass != null && filterClass.equals(configuration.filterClass)) {
        matches.add(copyConfiguration(configuration));
      }
    }
    return matches;
  }

  @Override
  public IParameters getParameters(FilterConfiguration config) {
    return copyParameters(resolveConfiguration(config));
  }

  @Override
  public IParameters getParameters(FilterConfiguration config, IFilter existingFilter) {
    return copyParameters(resolveConfiguration(config));
  }

  @Override
  public FilterConfiguration createCustomConfiguration(FilterConfiguration baseConfig) {
    throw unsupported();
  }

  @Override
  public IParameters getCustomParameters(FilterConfiguration config, IFilter existingFilter) {
    throw unsupported();
  }

  @Override
  public IParameters getCustomParameters(FilterConfiguration config) {
    throw unsupported();
  }

  @Override
  public Iterator<FilterConfiguration> iterator() {
    return getAllConfigurations();
  }

  @Override
  public void forEach(Consumer<? super FilterConfiguration> action) {
    copyConfigurations(configurationsById.values()).forEach(action);
  }

  @Override
  public Spliterator<FilterConfiguration> spliterator() {
    return copyConfigurations(configurationsById.values()).spliterator();
  }

  private boolean canReuse(IFilter existingFilter, String filterClass) {
    return existingFilter != null && existingFilter.getClass().getName().equals(filterClass);
  }

  private IFilter instantiateFilter(String filterClass) {
    try {
      Class<?> type = Thread.currentThread().getContextClassLoader().loadClass(filterClass);
      return (IFilter) type.getDeclaredConstructor().newInstance();
    } catch (ReflectiveOperationException e) {
      throw new OkapiFilterCreationException("Could not instantiate: " + filterClass, e);
    }
  }

  private FilterConfiguration resolveConfiguration(FilterConfiguration config) {
    if (config == null) {
      return null;
    }
    if (config.configId != null) {
      FilterConfiguration stored = configurationsById.get(config.configId);
      if (stored != null) {
        return stored;
      }
    }
    return config;
  }

  private IParameters copyParameters(FilterConfiguration configuration) {
    if (configuration == null || configuration.parameters == null) {
      return null;
    }
    return configuration.parameters.copy();
  }

  private List<FilterConfiguration> copyConfigurations(
      Iterable<FilterConfiguration> configurations) {
    List<FilterConfiguration> copies = new ArrayList<>();
    for (FilterConfiguration configuration : configurations) {
      copies.add(copyConfiguration(configuration));
    }
    return copies;
  }

  private FilterConfiguration copyConfiguration(FilterConfiguration configuration) {
    if (configuration == null) {
      return null;
    }
    FilterConfiguration copy = new FilterConfiguration();
    copy.configId = configuration.configId;
    copy.filterClass = configuration.filterClass;
    copy.parametersLocation = configuration.parametersLocation;
    copy.parameters = configuration.parameters == null ? null : configuration.parameters.copy();
    copy.name = configuration.name;
    copy.description = configuration.description;
    copy.custom = configuration.custom;
    copy.mimeType = configuration.mimeType;
    copy.classLoader = configuration.classLoader;
    copy.extensions = configuration.extensions;
    return copy;
  }
}
