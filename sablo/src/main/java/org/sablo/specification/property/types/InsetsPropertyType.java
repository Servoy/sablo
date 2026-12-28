/*
 * Copyright (C) 2014 Servoy BV
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.sablo.specification.property.types;

import java.awt.Insets;

import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.sablo.specification.PropertyDescription;
import org.sablo.specification.property.IBrowserConverterContext;
import org.sablo.specification.property.IClassPropertyType;
import org.sablo.util.ValueReference;
import org.sablo.websocket.utils.JSONUtils;

/**
 * @author jcompagner
 *
 */
public class InsetsPropertyType extends DefaultPropertyType<Insets> implements IClassPropertyType<Insets>
{

	public static final InsetsPropertyType INSTANCE = new InsetsPropertyType();
	public static final String TYPE_NAME = "insets";

	private static final Logger log = LoggerFactory.getLogger(InsetsPropertyType.class.getCanonicalName());

	protected InsetsPropertyType()
	{
	}

	@Override
	public String getName()
	{
		return TYPE_NAME;
	}

	@Override
	public Insets fromJSON(Object newValue, Insets previousValue, PropertyDescription pd, IBrowserConverterContext dataConverterContext,
		ValueReference<Boolean> returnValueAdjustedIncommingValue)
	{
		int top = 0;
		int right = 0;
		int bottom = 0;
		int left = 0;
		if (newValue instanceof JSONObject)
		{
			JSONObject json = (JSONObject)newValue;
			top = parsePadding(json.optString("paddingTop", "0px"), previousValue != null ? previousValue.top : 0);
			left = parsePadding(json.optString("paddingLeft", "0px"), previousValue != null ? previousValue.left : 0);
			bottom = parsePadding(json.optString("paddingBottom", "0px"), previousValue != null ? previousValue.bottom : 0);
			right = parsePadding(json.optString("paddingRight", "0px"), previousValue != null ? previousValue.right : 0);
		}
		return new Insets(top, left, bottom, right);
	}

	private static int parsePadding(String value, int fallback)
	{
		String parsable = value;
		if (parsable.endsWith("px")) parsable = parsable.substring(0, parsable.length() - 2);
		try
		{
			return Integer.parseInt(parsable.trim());
		}
		catch (NumberFormatException e)
		{
			log.warn("Invalid padding received from browser: '" + value + "'; using " + fallback);
			return fallback;
		}
	}


	@Override
	public JSONWriter toJSON(JSONWriter writer, String key, Insets i, PropertyDescription pd, IBrowserConverterContext dataConverterContext)
		throws JSONException
	{
		JSONUtils.addKeyIfPresent(writer, key);
		writer.object();
		writer.key("paddingTop").value(i.top + "px");
		writer.key("paddingBottom").value(i.bottom + "px");
		writer.key("paddingLeft").value(i.left + "px");
		writer.key("paddingRight").value(i.right + "px");
		return writer.endObject();
	}

	@Override
	public Class<Insets> getTypeClass()
	{
		return Insets.class;
	}

}
