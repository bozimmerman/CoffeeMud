package com.planet_ink.coffee_mud.Locales;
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
 * A place to keep a mob or item which must be remembered but must not be
 * played: anything standing in one of these is being held for a player who
 * has gone to another mud, and is not part of the world.<br>
 * Nothing moves in or out of a marker; things are put in and taken out by
 * the code that is holding them.<br>
 * The room an object is in tells whether it is being held, so no mark of
 * any kind is written into the object itself.
 *
 * @see com.planet_ink.coffee_mud.Locales.TransferRoom
 *
 * @author Bo Zimmerman
 *
 */
public class ForeignRoom extends ThinRoom
{
	@Override
	public String ID()
	{
		return "ForeignRoom";
	}

	@Override
	public String Name()
	{
		final String s = super.Name();
		if(s == null)
			return "a holding place";
		return s;
	}

	@Override
	public String displayText()
	{
		return Name();
	}

	@Override
	public void send(final MOB source, final CMMsg msg)
	{
		if(msg == null)
			return;
		final List<Runnable> trails = msg.trailerRunnables();
		if((trails != null) && (trails.size() > 0))
		{
			for(final Runnable r : trails)
				CMLib.threads().executeRunnable(r);
		}
	}

	@Override
	public boolean okMessage(final Environmental myHost, final CMMsg msg)
	{
		return super.okMessage(myHost, msg);
	}
}
