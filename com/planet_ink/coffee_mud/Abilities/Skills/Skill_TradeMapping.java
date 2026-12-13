package com.planet_ink.coffee_mud.Abilities.Skills;
import com.planet_ink.coffee_mud.core.interfaces.*;
import com.planet_ink.coffee_mud.core.*;
import com.planet_ink.coffee_mud.core.collections.*;
import com.planet_ink.coffee_mud.Abilities.interfaces.*;
import com.planet_ink.coffee_mud.Areas.interfaces.*;
import com.planet_ink.coffee_mud.Behaviors.interfaces.*;
import com.planet_ink.coffee_mud.CharClasses.interfaces.*;
import com.planet_ink.coffee_mud.Commands.interfaces.*;
import com.planet_ink.coffee_mud.Common.interfaces.*;
import com.planet_ink.coffee_mud.Exits.interfaces.*;
import com.planet_ink.coffee_mud.Items.interfaces.*;
import com.planet_ink.coffee_mud.Libraries.interfaces.*;
import com.planet_ink.coffee_mud.Locales.interfaces.*;
import com.planet_ink.coffee_mud.MOBS.interfaces.*;
import com.planet_ink.coffee_mud.Races.interfaces.*;

import java.util.*;

/*
   Copyright 2026-2026 Bo Zimmerman

   Licensed under the Apache License, Version 2.0 (the "License");
   you may not use this file except in compliance with the License.
   You may obtain a copy of the License at

	   http://www.apache.org/licenses/LICENSE-2.0

   Unless required by applicable law or agreed to in writing, software
   distributed under the License is distributed on an "AS IS" BASIS,
   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
   See the License for the specific language governing permissions and
   limitations under the License.
*/

/**
 * A trade map records the trade routes a traveller walks, which means streets,
 * roads and large caves, and nothing else.  The paper itself holds the room
 * records, so the map is drawn by the ordinary map code once it is read.
 */
public class Skill_TradeMapping extends Skill_Map
{
	@Override
	public String ID()
	{
		return "Skill_TradeMapping";
	}

	private final static String	localizedName	= CMLib.lang().L("Make Trade Maps");

	@Override
	public String name()
	{
		return localizedName;
	}

	private final static String	localizedStaticDisplay	= CMLib.lang().L("(Trade Mapping)");

	@Override
	public String displayText()
	{
		return localizedStaticDisplay;
	}

	private static final String[]	triggerStrings	= I(new String[] { "TRADEMAPPING", "TRADEMAP" });

	@Override
	public String[] triggerStrings()
	{
		return triggerStrings;
	}

	private final static String[]	TRADE_ROOM_IDS	= new String[]
	{
		"CityStreet",
		"UndergroundCityStreet",
		"UnderwaterCityStreet",
		"Road",
		"LongRoad",
		"LongestRoad",
		"RoadGrid",
		"RoadThinGrid",
		"LargeCaveRoom"
	};

	@Override
	public int abstractQuality()
	{
		return Ability.QUALITY_BENEFICIAL_SELF;
	}

	@Override
	protected String getMapClass()
	{
		return "TradeMap";
	}

	@Override
	protected boolean isMappableRoom(final Room R)
	{
		return (R != null) && CMParms.containsIgnoreCase(TRADE_ROOM_IDS, R.ID());
	}
}
